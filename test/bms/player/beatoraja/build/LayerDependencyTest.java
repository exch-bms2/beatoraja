package bms.player.beatoraja.build;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.spi.ToolProvider;

import bms.player.beatoraja.MainController;

/**
 * 層の逆向きの依存を増やさないための検査。層は layers.txt、既存の逆依存は reverse-dependencies.txt にある。
 * 解消した逆依存も失敗にするので、一覧は減る方向にだけ変わる。
 *
 * Keeps classes from using a layer above their own. Known cases are listed, and a listed case that is gone
 * fails too, so the list only shrinks. Reads compiled classes: a constant that javac inlines is not a dependency here.
 *
 * JavaFX はランチャーだけが使い、ランチャーは MainLoader だけが起動する。ゲームを JavaFX なしで動かせるようにするため。
 * Only the launcher uses JavaFX, and only MainLoader opens the launcher, so that the game runs without JavaFX.
 */
public final class LayerDependencyTest {
    private static final String ROOT = "bms.player.beatoraja.";
    private static final String RESOURCES = "/architecture/";
    private static final String KNOWN = "reverse-dependencies.txt";
    private static final String LAUNCHER = "launcher.";
    private static final String LAUNCHER_ENTRY = "MainLoader";

    record Dependency(String from, String to) {
        @Override public String toString() { return from + " -> " + to; }
    }

    public static void main(String[] args) throws Exception {
        verifyRules();
        Layers layers = Layers.parse(lines("layers.txt"));
        Path classes = Path.of(MainController.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        SortedSet<String> known = new TreeSet<>(lines(KNOWN));

        SortedSet<String> names = classNames(classes);
        List<Dependency> all = dependencies(classes);
        List<Dependency> dependencies = all.stream().filter(dependency -> !isJavaFx(dependency.to)).toList();
        // jdeps の出力を読めなくなったときに、検査が素通りしないようにする。 / Never pass because nothing was read.
        int javaFx = all.size() - dependencies.size();
        if (names.size() < 400 || dependencies.size() < 2000 || javaFx < 100)
            throw new AssertionError("Too little was read: " + names.size() + " classes, " + dependencies.size()
                    + " dependencies, " + javaFx + " on JavaFX");

        List<String> problems = new ArrayList<>(layers.unknownNames(names));
        for (String name : names) {
            if (layers.of(name) < 0) problems.add("No layer for " + name + ": put it in a feature package or add it to layers.txt");
        }
        SortedSet<String> found = layers.reverse(dependencies);
        difference(found, known).forEach(line -> problems.add("New reverse dependency: " + line));
        difference(known, found).forEach(line -> problems.add("Resolved, remove it from " + KNOWN + ": " + line));
        launcherLeaks(all).forEach(line -> problems.add("The game must not need JavaFX or the launcher: " + line));
        if (!problems.isEmpty())
            throw new AssertionError(problems.size() + " layer problem(s):\n" + String.join("\n", problems));
        System.out.println("LayerDependencyTest passed: " + dependencies.size() + " dependencies, "
                + known.size() + " known reverse dependencies");
    }

    /** The checks below must be able to fail. */
    private static void verifyRules() {
        Layers layers = Layers.parse(List.of("layer low", "package a", "class b.Low", "layer high", "package b", "class Top"));
        check(layers.of("a.sub.X") == 0 && layers.of("b.Low") == 0 && layers.of("b.X") == 1 && layers.of("Top") == 1, "layers");
        check(layers.of("Other") < 0 && layers.of("ab.X") < 0, "unassigned classes");
        check(layers.reverse(List.of(new Dependency("a.X", "b.X"), new Dependency("b.X", "a.X"),
                new Dependency("a.X", "b.Low"), new Dependency("b.X", "Top"))).equals(new TreeSet<>(List.of("a.X -> b.X"))), "reverse");
        check(layers.unknownNames(new TreeSet<>(List.of("a.X", "b.Low", "b.X"))).size() == 1, "stale names");
        check(launcherLeaks(List.of(new Dependency("launcher.X", "javafx.scene.Node"), new Dependency("launcher.X", "launcher.Y"),
                new Dependency("MainLoader", "launcher.X"), new Dependency("MainLoader", "javafx.scene.Node"),
                new Dependency("a.X", "launcher.X"))).equals(new TreeSet<>(List.of("MainLoader -> javafx.scene.Node", "a.X -> launcher.X"))), "launcher");
        check(simpleName("bms.player.beatoraja.play.Judge$Inner$1").equals("play.Judge"), "nested classes");
    }

    private static boolean isJavaFx(String name) {
        return name.startsWith("javafx.") || name.startsWith("com.sun.javafx.");
    }

    private static SortedSet<String> launcherLeaks(List<Dependency> dependencies) {
        SortedSet<String> result = new TreeSet<>();
        for (Dependency dependency : dependencies) {
            if (dependency.from.startsWith(LAUNCHER)) continue;
            if (isJavaFx(dependency.to) || dependency.to.startsWith(LAUNCHER) && !dependency.from.equals(LAUNCHER_ENTRY))
                result.add(dependency.toString());
        }
        return result;
    }

    private static final class Layers {
        private final Map<String, Integer> packages = new HashMap<>();
        private final Map<String, Integer> classes = new HashMap<>();

        static Layers parse(List<String> lines) {
            Layers result = new Layers();
            int layer = -1;
            for (String line : lines) {
                String[] words = line.split("\\s+");
                if (words[0].equals("layer")) {
                    layer++;
                    continue;
                }
                if (layer < 0 || !words[0].equals("package") && !words[0].equals("class"))
                    throw new AssertionError("layers.txt: " + line);
                Map<String, Integer> target = words[0].equals("package") ? result.packages : result.classes;
                for (int i = 1; i < words.length; i++) {
                    if (target.put(words[i], layer) != null) throw new AssertionError("layers.txt lists it twice: " + words[i]);
                }
            }
            return result;
        }

        /** -1 when the class has no layer. */
        int of(String name) {
            Integer layer = classes.get(name);
            for (int end = name.lastIndexOf('.'); layer == null && end > 0; end = name.lastIndexOf('.', end - 1))
                layer = packages.get(name.substring(0, end));
            return layer != null ? layer : -1;
        }

        SortedSet<String> reverse(List<Dependency> dependencies) {
            SortedSet<String> result = new TreeSet<>();
            for (Dependency dependency : dependencies) {
                int from = of(dependency.from), to = of(dependency.to);
                if (from >= 0 && from < to) result.add(dependency.toString());
            }
            return result;
        }

        List<String> unknownNames(SortedSet<String> names) {
            List<String> result = new ArrayList<>();
            for (String name : new TreeSet<>(classes.keySet()))
                if (!names.contains(name)) result.add("layers.txt names a missing class: " + name);
            for (String name : new TreeSet<>(packages.keySet()))
                if (names.stream().noneMatch(n -> n.startsWith(name + "."))) result.add("layers.txt names an empty package: " + name);
            return result;
        }
    }

    private static SortedSet<String> classNames(Path classes) throws IOException {
        SortedSet<String> result = new TreeSet<>();
        try (var files = Files.walk(classes)) {
            files.map(file -> classes.relativize(file).toString().replace('\\', '/')).filter(file -> file.endsWith(".class"))
                    .map(file -> file.substring(0, file.length() - ".class".length()).replace('/', '.'))
                    .filter(name -> name.startsWith(ROOT)).forEach(name -> result.add(simpleName(name)));
        }
        return result;
    }

    private static List<Dependency> dependencies(Path classes) {
        var output = new StringWriter();
        ToolProvider jdeps = ToolProvider.findFirst("jdeps").orElseThrow(() -> new AssertionError("jdeps requires a JDK"));
        var writer = new PrintWriter(output);
        int exit = jdeps.run(writer, writer, "-verbose:class", "-filter:none", classes.toString());
        writer.flush();
        if (exit != 0) throw new AssertionError("jdeps failed: " + exit + "\n" + output);
        return output.toString().lines().map(line -> line.trim().split("\\s+"))
                .filter(words -> words.length > 2 && words[1].equals("->") && words[0].startsWith(ROOT)
                        && (words[2].startsWith(ROOT) || isJavaFx(words[2])))
                .map(words -> new Dependency(simpleName(words[0]), isJavaFx(words[2]) ? words[2] : simpleName(words[2])))
                .filter(dependency -> !dependency.from.equals(dependency.to)).distinct().toList();
    }

    private static String simpleName(String className) {
        int nested = className.indexOf('$');
        return className.substring(ROOT.length(), nested < 0 ? className.length() : nested);
    }

    private static SortedSet<String> difference(SortedSet<String> from, SortedSet<String> remove) {
        SortedSet<String> result = new TreeSet<>(from);
        result.removeAll(remove);
        return result;
    }

    private static List<String> lines(String resource) throws IOException {
        try (var input = LayerDependencyTest.class.getResourceAsStream(RESOURCES + resource)) {
            if (input == null) throw new AssertionError("Missing test resource: " + resource);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
