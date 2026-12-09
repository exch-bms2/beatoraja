# Bundled IR Inputs

Place reviewed IR JARs and their private dependency JARs directly in this directory.
Use `./gradlew fatJar distZip -PincludeTrustedIr=true` to include them.
The default is off. These files are never added to the parent JVM classpath.

Fat JARs preserve the original JARs as nested resources. Worker startup verifies
and extracts them to a private temporary directory. Thin distributions put the
original JARs in `ir/`. Ordinary external IR discovery remains supported.

Only direct `.jar` / `.JAR` files are inputs; symbolic links are rejected.
Use portable filenames (ASCII letters/digits, spaces, dots, underscores,
hyphens or parentheses). Do not commit credentials with these artifacts.
Bundling is not an OS sandbox: worker code still has the user's OS permissions.
