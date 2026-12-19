package bms.player.beatoraja.tool;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Reads metadata only. Discovery never launches commands or grants approval. */
public final class ToolRegistry {
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    public enum Lifecycle { PERSISTENT, ON_DEMAND }
    public enum Source { DOWNLOADER, TOOL }

    public record Tool(String id, String name, String version, Path directory, Source source,
                       Lifecycle lifecycle, Set<Integer> protocols, Map<String, Set<Integer>> capabilities,
                       List<String> command, Optional<List<String>> gui) {
        public int selectProtocol(int... supported) {
            return Arrays.stream(supported).filter(protocols::contains).max().orElse(-1);
        }

        public boolean supports(String capability, int version) {
            return capabilities.getOrDefault(capability, Set.of()).contains(version);
        }
    }

    public record Entry(String id, Tool tool, boolean duplicate, String error) {}

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static String currentOs() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("win")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "macos";
        return "linux";
    }

    public static List<String> resolve(Path dir, JsonNode value, Path javaHome) {
        if (!value.isArray() || value.isEmpty() || value.size()>64)
            throw new IllegalArgumentException("Invalid command array");
        List<String> args = new ArrayList<>();
        for (JsonNode v : value) {
            if (!v.isTextual() || v.textValue().length()>4096 || v.textValue().indexOf(0)>=0)
                throw new IllegalArgumentException("Invalid command argument");
            args.add(v.textValue());
        }
        String exe = args.get(0);
        if (exe.isBlank()) throw new IllegalArgumentException("Missing executable");
        if (exe.equals("${java}") || exe.equals("java")) {
            Path java = javaHome.resolve("bin").resolve(currentOs().equals("windows") ? "java.exe" : "java");
            if (!Files.isRegularFile(java)) throw new IllegalArgumentException("Java executable not found: "+java);
            args.set(0, java.toString());
        } else if (!Path.of(exe).isAbsolute()) {
            Path local = dir.resolve(exe).normalize();
            if (!local.startsWith(dir)) throw new IllegalArgumentException("Executable outside tool directory");
            if (exe.contains("/") || exe.contains("\\") || Files.isRegularFile(local))
                args.set(0,local.toString());
        }
        return List.copyOf(args);
    }

    private static String text(JsonNode node, String key, int max) {
        String value = node.path(key).textValue();
        if (value==null || value.isBlank() || value.length()>max)
            throw new IllegalArgumentException("Invalid "+key);
        return value;
    }

    private static Set<Integer> versions(JsonNode list) {
        if (!list.isArray() || list.isEmpty() || list.size()>16)
            throw new IllegalArgumentException("Missing or invalid version list");
        Set<Integer> result = new HashSet<>();
        for (JsonNode item : list) {
            if (!item.isInt() || item.intValue()<1) throw new IllegalArgumentException("Invalid version");
            result.add(item.intValue());
        }
        return Set.copyOf(result);
    }

    // Only inspect host libraries declared by this provider. Never execute probing commands.
    private static void checkHostLibraries(Path directory, JsonNode libraries) throws IOException {
        if (!libraries.isObject() || libraries.isEmpty() || libraries.size()>8)
            throw new IOException("Invalid hostLibraries");
        Path lib = directory.resolve("../../lib").normalize();
        for (var fields = libraries.fields(); fields.hasNext();) {
            var field = fields.next();
            String name = field.getKey();
            if (!name.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}\\.jar")
                    || !field.getValue().asText().matches("[0-9a-f]{64}"))
                throw new IOException("Invalid host library declaration");
            Path file = lib.resolve(name);
            if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing lib/"+name);
            try (var input = Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                var digest = java.security.MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[32768];
                long length = 0;
                for (int n; (n=input.read(buffer))!=-1;) {
                    if ((length+=n)>16L*1024*1024) throw new IOException("Oversized lib/"+name);
                    digest.update(buffer,0,n);
                }
                if (!HexFormat.of().formatHex(digest.digest()).equals(field.getValue().asText()))
                    throw new IOException("Unsupported lib/"+name+" (SHA-256)");
            } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        }
    }

    public static Tool load(Path directory, Source source) throws IOException {
        return load(directory,source,false);
    }

    private static Tool load(Path directory, Source source, boolean inspectLibraries) throws IOException {
        Path dir = directory.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(dir) || Files.isSymbolicLink(dir.getParent()))
            throw new IOException("Linked tool directory: "+dir);
        String id = dir.getFileName().toString();
        if (!validId(id)) throw new IllegalArgumentException("Invalid tool id: "+id);
        boolean legacy = source==Source.DOWNLOADER;
        Path file = dir.resolve(legacy ? "downloader.json" : "tool.json");
        int limit = legacy ? 65536 : 1<<20;
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>limit)
            throw new IOException("Missing or oversized manifest: "+file);
        JsonNode root;
        try (InputStream input = Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(limit+1);
            if (bytes.length>limit) throw new IOException("Oversized manifest");
            root = JSON.readTree(bytes);
        }
        if (!root.path("manifestVersion").isInt() || root.path("manifestVersion").intValue()!=1)
            throw new IllegalArgumentException("Unsupported manifestVersion");
        String name = text(root,"name",256), version = text(root,"version",64);
        Map<String, Set<Integer>> caps = new TreeMap<>();
        Lifecycle lifecycle;
        if (legacy) {
            lifecycle = Lifecycle.PERSISTENT;
            caps.put("song.download",Set.of(1));
            caps.put("library.notify",Set.of(1)); // protocol 1 accepts library/added
        } else {
            // Discovery supplies launcher diagnostics. The child rechecks before class loading.
            if (inspectLibraries && root.has("hostLibraries")) checkHostLibraries(dir,root.get("hostLibraries"));
            JsonNode declared = root.path("capabilities");
            if (!declared.isObject() || declared.isEmpty()) throw new IllegalArgumentException("Missing capabilities");
            declared.fieldNames().forEachRemaining(key -> caps.put(key, versions(declared.get(key))));
            boolean oldBrewer = id.equals("bmsbrewer") && name.equals("BMSBrewer")
                    && !root.has("id") && !root.has("lifecycle")
                    && caps.getOrDefault("preview.generate",Set.of()).contains(1);
            if (!oldBrewer && !id.equals(text(root,"id",64))) throw new IllegalArgumentException("Tool id mismatch");
            lifecycle = oldBrewer ? Lifecycle.ON_DEMAND : switch (text(root,"lifecycle",32)) {
                case "persistent" -> Lifecycle.PERSISTENT;
                case "on-demand" -> Lifecycle.ON_DEMAND;
                default -> throw new IllegalArgumentException("Unknown lifecycle");
            };
        }
        JsonNode rpc = legacy ? root : root.path("rpc");
        Set<Integer> protocols = versions(rpc.path("protocol"));
        Path home = Path.of(System.getProperty("java.home"));
        List<String> command = resolve(dir,rpc.path("command").path(currentOs()),home);
        Optional<List<String>> gui = Optional.empty();
        if (root.path("gui").has(currentOs())) {
            try {
                gui = Optional.of(resolve(dir,root.get("gui").get(currentOs()),home));
            } catch (IllegalArgumentException ex) {
                Logger.getGlobal().warning(id+" GUI: "+ex.getMessage());
            }
        }
        return new Tool(id,name,version,dir,source,lifecycle,protocols,Map.copyOf(caps),command,gui);
    }

    public List<Entry> discover(Path root) throws IOException {
        Map<String,EnumSet<Source>> ids = new TreeMap<>();
        for (Source source : Source.values()) {
            Path base = root.resolve(source==Source.TOOL ? "tools" : "downloader");
            if (!Files.isDirectory(base)) continue;
            try (DirectoryStream<Path> dirs = Files.newDirectoryStream(base)) {
                for (Path dir : dirs) {
                    String id = dir.getFileName().toString();
                    if (validId(id) && (Files.isDirectory(dir) || Files.isSymbolicLink(dir)))
                        ids.computeIfAbsent(id,k -> EnumSet.noneOf(Source.class)).add(source);
                }
            }
        }
        List<Entry> result = new ArrayList<>();
        for (var item : ids.entrySet()) {
            String id = item.getKey();
            boolean duplicate = item.getValue().size()>1;
            Source chosen = item.getValue().contains(Source.TOOL) ? Source.TOOL : Source.DOWNLOADER;
            Path dir = root.resolve(chosen==Source.TOOL ? "tools" : "downloader").resolve(id);
            try {
                result.add(new Entry(id,load(dir,chosen,true),duplicate,null));
            } catch (IOException | IllegalArgumentException ex) {
                result.add(new Entry(id,null,duplicate,ex.getMessage()));
            }
        }
        return List.copyOf(result);
    }
}
