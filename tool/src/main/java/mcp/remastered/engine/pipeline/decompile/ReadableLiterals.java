package mcp.remastered.engine.pipeline.decompile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Gives well known constants their names back without changing a single bit of them.
 *
 * <p>Vineflower can name constants on its own, but it writes a double as a float literal and expands
 * constants into unparenthesised arithmetic. Such sources compile and compute something else, so the
 * decompiler is told to keep the literals and this class names the ones that have an exact
 * equivalent of the same type.</p>
 */
public final class ReadableLiterals {
    /** Strings, characters and comments are matched first so that numbers inside them are left alone. */
    private static final Pattern TOKEN = Pattern.compile(
            "\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'|//[^\\n]*|/\\*[\\s\\S]*?\\*/"
                    + "|(?<![\\w$.])(?<special>-?[01]\\.0F? / 0\\.0F?)(?![\\w.])"
                    + "|(?<![\\w$.])(?<min>-(?:2147483648|9223372036854775808L))(?![\\w.])"
                    + "|(?<![\\w$.])(?<number>\\d+(?:\\.\\d+)?(?:E-?\\d+)?[FL]?)(?![\\w.])");

    private static final Map<String, String> SPECIAL = Map.of(
            "1.0F / 0.0F", "Float.POSITIVE_INFINITY",
            "-1.0F / 0.0F", "Float.NEGATIVE_INFINITY",
            "0.0F / 0.0F", "Float.NaN",
            "1.0 / 0.0", "Double.POSITIVE_INFINITY",
            "-1.0 / 0.0", "Double.NEGATIVE_INFINITY",
            "0.0 / 0.0", "Double.NaN");

    private static final Map<Object, String> NAMED = named();

    private ReadableLiterals() {
    }

    /**
     * Names the constants of every source file of a folder.
     *
     * @param sources the folder of the decompiled sources
     * @throws IOException when a file cannot be read or written
     */
    public static void apply(Path sources) throws IOException {
        List<Path> files;
        try (Stream<Path> tree = Files.walk(sources)) {
            files = tree.filter(path -> path.toString().endsWith(".java")).toList();
        }
        try {
            files.parallelStream().forEach(ReadableLiterals::rewrite);
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    private static void rewrite(Path file) {
        try {
            String source = Files.readString(file);
            String named = apply(source);
            if (!named.equals(source)) {
                Files.writeString(file, named);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Names the constants of a source file.
     *
     * @param source the source code
     * @return the source code with named constants
     */
    static String apply(String source) {
        return TOKEN.matcher(source).replaceAll(match -> Matcher.quoteReplacement(replacement(match.group(),
                match.start("special") >= 0, match.start("min") >= 0, match.start("number") >= 0)));
    }

    private static String replacement(String token, boolean special, boolean min, boolean number) {
        if (special) {
            return SPECIAL.getOrDefault(token, token);
        }
        if (min) {
            return token.endsWith("L") ? "Long.MIN_VALUE" : "Integer.MIN_VALUE";
        }
        if (!number) {
            return token;
        }
        if (token.equals("2147483647")) {
            return "Integer.MAX_VALUE";
        }
        if (token.equals("9223372036854775807L")) {
            return "Long.MAX_VALUE";
        }
        if (token.endsWith("F")) {
            return NAMED.getOrDefault(Float.valueOf(token), token);
        }
        if (token.indexOf('.') < 0) {
            return token;
        }
        double value = Double.parseDouble(token);
        String name = NAMED.get(value);
        if (name != null) {
            return name;
        }
        float narrow = (float) value;
        if (narrow != value || Float.isInfinite(narrow)) {
            return token;
        }
        String floatName = NAMED.get(narrow);
        if (floatName != null) {
            return "(double)" + floatName;
        }
        String literal = narrow + "F";
        return literal.length() + "(double)".length() < token.length() ? "(double)" + literal : token;
    }

    /**
     * Lists the constants that have a name. Each value is computed by the very expression it is
     * replaced with, so the two cannot disagree.
     *
     * @return the expression of every named constant, by value
     */
    private static Map<Object, String> named() {
        Map<Object, String> names = new HashMap<>();
        names.put(Float.MAX_VALUE, "Float.MAX_VALUE");
        names.put(Double.MAX_VALUE, "Double.MAX_VALUE");
        names.put(Math.PI, "Math.PI");
        names.put((float) Math.PI, "(float)Math.PI");
        names.put(180.0F / (float) Math.PI, "(180.0F / (float)Math.PI)");
        names.put(180.0 / Math.PI, "(180.0 / Math.PI)");
        names.put(Math.PI / 180.0, "(Math.PI / 180.0)");
        names.put((float) (Math.PI / 180.0), "(float) (Math.PI / 180.0)");
        names.put(Math.PI * 2, "(Math.PI * 2)");
        names.put((float) (Math.PI * 2), "(float) (Math.PI * 2)");
        names.put((float) (Math.PI * 3.0 / 4.0), "(float) (Math.PI * 3.0 / 4.0)");
        names.put((float) (Math.PI * 3.0 / 2.0), "(float) (Math.PI * 3.0 / 2.0)");
        names.put((float) (Math.PI * 2.0 / 9.0), "(float) (Math.PI * 2.0 / 9.0)");
        for (int divisor : new int[]{2, 3, 4, 5, 6, 8, 9, 10, 12, 16, 18}) {
            names.put(Math.PI / divisor, "(Math.PI / " + divisor + ")");
            names.put((float) (Math.PI / divisor), "(float) (Math.PI / " + divisor + ")");
        }
        return Map.copyOf(names);
    }
}
