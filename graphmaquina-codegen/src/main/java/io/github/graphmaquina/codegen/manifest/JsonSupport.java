package io.github.graphmaquina.codegen.manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import com.google.gson.stream.MalformedJsonException;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.FileKind;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.EOFException;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Strict JSON tree plumbing shared by {@link ManifestCodec} and {@link GenerationModelJson}: reading a document
 * into a {@link JsonObject} tree while rejecting duplicate keys, and typed, null-checked member access that
 * reports every violation as a {@link CodegenException} with code SG602. A document that is not
 * well-formed strict JSON, holds bytes that are not UTF-8 text, escapes a surrogate that is not half of a pair in a
 * string or a name, carries content after its end or holds a number whose exponent lies beyond the range a
 * {@link BigDecimal} holds is reported the same way, naming its file.
 *
 * <p>Package-private: {@link ManifestCodec} is the only public JSON boundary of this package.
 */
final class JsonSupport {

    /** The segment that leads out of a directory. */
    private static final Path PARENT = Path.of("..");

    private JsonSupport() {
    }

    /**
     * Opens a strict, UTF-8, two-space-indented writer for {@code path}, which breaks lines with LF and adds none
     * after the document.
     */
    static JsonWriter newWriter(Path path) throws IOException {
        return newWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8));
    }

    /** The same writer over {@code out}, for a document that is assembled before it is written. */
    static JsonWriter newWriter(Writer out) {
        JsonWriter writer = new JsonWriter(out);
        writer.setStrictness(Strictness.STRICT);
        writer.setIndent("  ");
        return writer;
    }

    /**
     * Reads {@code path} as a single strict JSON object, rejecting duplicate keys anywhere in the document.
     *
     * @throws CodegenException SG602 naming {@code path} if the document is not well-formed
     *     strict JSON, for example because a write was interrupted, holds bytes that are not UTF-8 text, as a
     *     write cut off inside a multi-byte character leaves, escapes in a string or a name a surrogate that is not
     *     half of a pair, which no UTF-8 file can hold, carries content after its end, or holds a number,
     *     wherever it stands, whose exponent lies beyond the range a {@link BigDecimal} holds, such as
     *     {@code 1e99999999999}
     * @throws IOException if {@code path} cannot be opened or read
     */
    static JsonObject readObject(Path path) throws IOException {
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(path, StandardCharsets.UTF_8))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement element;
            try {
                element = parseStrict(reader, path);
                requireEndOfDocument(reader, path);
            } catch (MalformedJsonException | EOFException malformed) {
                throw malformed(path, describe(malformed));
            } catch (CharacterCodingException undecodable) {
                // The reader decodes a whole buffer ahead of the token it reads, so no position would be exact.
                throw malformed(path, "bytes that are not UTF-8 text");
            }
            return asObject(element, path);
        }
    }

    /** The refusal of {@code file}, whose text is not the strict JSON these files hold, as {@code problem} says. */
    private static CodegenException malformed(Path file, String problem) {
        return new CodegenException(DiagnosticCode.SG602, "malformed JSON in " + file + ": " + problem);
    }

    /**
     * Refuses anything but whitespace after the document. A strict reader reports such content as a syntax
     * error of its own rather than as a token, so both are read here as the same trailing content.
     */
    private static void requireEndOfDocument(JsonReader reader, Path file) throws IOException {
        boolean ended;
        try {
            ended = reader.peek() == JsonToken.END_DOCUMENT;
        } catch (MalformedJsonException trailing) {
            ended = false;
        }
        if (!ended) {
            throw new CodegenException(DiagnosticCode.SG602, "unexpected trailing content in " + file);
        }
    }

    /**
     * The reader's own description of a syntax error, which ends with its position: only its first line, since
     * the next one links a troubleshooting guide, and without the advice to accept the document leniently,
     * which nobody reading these files can follow.
     */
    private static String describe(IOException malformed) {
        String message = String.valueOf(malformed.getMessage());
        int lineBreak = message.indexOf('\n');
        String firstLine = lineBreak < 0 ? message : message.substring(0, lineBreak);
        return firstLine.replace("Use JsonReader.setStrictness(Strictness.LENIENT) to accept malformed JSON",
                "content that strict JSON does not allow");
    }

    private static JsonElement parseStrict(JsonReader reader, Path file) throws IOException {
        JsonToken token = reader.peek();
        return switch (token) {
            case BEGIN_OBJECT -> {
                reader.beginObject();
                JsonObject object = new JsonObject();
                while (reader.hasNext()) {
                    String name = paired(reader.nextName(), reader::getPath, file);
                    if (object.has(name)) {
                        throw new CodegenException(DiagnosticCode.SG602,
                                "duplicate key '" + name + "' in " + file);
                    }
                    object.add(name, parseStrict(reader, file));
                }
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                reader.beginArray();
                JsonArray array = new JsonArray();
                while (reader.hasNext()) {
                    array.add(parseStrict(reader, file));
                }
                reader.endArray();
                yield array;
            }
            case STRING -> new JsonPrimitive(paired(reader.nextString(), reader::getPreviousPath, file));
            case NUMBER -> {
                String text = reader.nextString();
                try {
                    yield new JsonPrimitive(new BigDecimal(text));
                } catch (NumberFormatException outOfRange) {
                    // Well-formed JSON all the same, such as 1e99999999999: no BigDecimal holds that exponent.
                    throw new CodegenException(DiagnosticCode.SG602,
                        "number with an exponent out of range in " + file + ": "
                        + text + describePlace(reader.getPreviousPath()));
                }
            }
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> {
                reader.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new CodegenException(DiagnosticCode.SG602,
                    "unexpected token " + token + " in " + file);
        };
    }

    /**
     * {@code text}, a string or a name read at the place {@code placeDescription} names, refused when it holds a
     * surrogate that is not half of a pair: strict JSON can escape one, but no UTF-8 file can hold it, so the tools
     * could not write it back. The place is named with such a surrogate escaped, as the message itself must be text. It
     * is asked for only then, before the reader moves on, since the reader builds a new text each time it describes
     * one.
     */
    private static String paired(String text, Supplier<String> placeDescription, Path file) {
        int index = 0;
        while (index < text.length()) {
            int codePoint = text.codePointAt(index);
            if (Character.charCount(codePoint) == 1 && Character.isSurrogate((char) codePoint)) {
                throw malformed(file, "an unpaired surrogate " + escaped(Character.toString(codePoint))
                    + describePlace(escaped(placeDescription.get())));
            }
            index += Character.charCount(codePoint);
        }
        return text;
    }

    /** Says, after what a document holds, the place it stands at, which the reader describes. */
    private static String describePlace(String placeDescription) {
        return " at path " + placeDescription;
    }

    /** {@code text} with every surrogate that is not half of a pair written as its Unicode escape. */
    private static String escaped(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        text.codePoints().forEach((int codePoint) -> escaped.append(
                Character.charCount(codePoint) == 1 && Character.isSurrogate((char) codePoint)
                        ? JavaSyntax.escapeUnit((char) codePoint)
                        : Character.toString(codePoint)));
        return escaped.toString();
    }

    /** Writes the name of {@code member}, whose value the caller writes next. */
    static JsonWriter name(JsonWriter writer, JsonMember member) throws IOException {
        return writer.name(member.memberName().value());
    }

    private static JsonElement requireMember(JsonObject object, JsonMember member, Path file) {
        JsonElement element = object.get(member.memberName().value());
        if (element == null || element.isJsonNull()) {
            throw new CodegenException(DiagnosticCode.SG602, "missing " + member.describe() + " in " + file);
        }
        return element;
    }

    /** The value the member holds, which must be of {@code kind}. */
    private static JsonElement requireMember(JsonObject object, JsonMember member, JsonKind kind, Path file) {
        JsonElement element = requireMember(object, member, file);
        if (!kind.isOf(element)) {
            throw new CodegenException(DiagnosticCode.SG602, member.describe() + " must be " + kind + " in " + file);
        }
        return element;
    }

    /** The string the member holds, made what {@code fromText} makes of it, such as a name. */
    static <T> T requireString(JsonObject object, JsonMember member, Function<String, T> fromText, Path file) {
        return fromText.apply(requireMember(object, member, JsonKind.STRING, file).getAsString());
    }

    /** The member as an {@code int}, refusing a fraction or a value outside that range instead of truncating it. */
    static int requireInt(JsonObject object, JsonMember member, Path file) {
        return requireInteger(object, member, Integer.SIZE, BigDecimal::intValueExact, file);
    }

    /** The member as a {@code long}, refusing a fraction or a value outside that range instead of truncating it. */
    static long requireLong(JsonObject object, JsonMember member, Path file) {
        return requireInteger(object, member, Long.SIZE, BigDecimal::longValueExact, file);
    }

    /** The number the member holds as {@code exactly} makes it an integer of {@code bits} bits, refusing any other. */
    private static <N> N requireInteger(JsonObject object, JsonMember member, int bits,
            Function<BigDecimal, N> exactly, Path file) {
        BigDecimal value = requireMember(object, member, JsonKind.NUMBER, file).getAsBigDecimal();
        try {
            return exactly.apply(value);
        } catch (ArithmeticException inexact) {
            throw new CodegenException(DiagnosticCode.SG602, member.describe() + " must be a " + bits
                + "-bit integer in " + file + ", but is " + value);
        }
    }

    static boolean requireBoolean(JsonObject object, JsonMember member, Path file) {
        return requireMember(object, member, JsonKind.BOOLEAN, file).getAsBoolean();
    }

    static JsonObject requireObject(JsonObject object, JsonMember member, Path file) {
        return asObject(requireMember(object, member, file), file);
    }

    static JsonObject asObject(JsonElement element, Path file) {
        if (!element.isJsonObject()) {
            throw new CodegenException(DiagnosticCode.SG602, "expected a JSON object in " + file);
        }
        return element.getAsJsonObject();
    }

    static JsonArray requireArray(JsonObject object, JsonMember member, Path file) {
        return requireMember(object, member, JsonKind.ARRAY, file).getAsJsonArray();
    }

    /**
     * The strings the member holds, each made what {@code fromText} makes of it, such as a name. All of them are known
     * to be strings before the first is made anything, so what the document gets wrong is reported before what they
     * say.
     */
    static <T> List<T> requireStringArray(JsonObject object, JsonMember member, Function<String, T> fromText,
            Path file) {
        JsonArray array = requireArray(object, member, file);
        List<String> texts = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            if (!JsonKind.STRING.isOf(element)) {
                throw new CodegenException(DiagnosticCode.SG602,
                        member.describe() + " must contain only strings in " + file);
            }
            texts.add(element.getAsString());
        }
        return texts.stream().map(fromText).toList();
    }

    /** The member as {@link #requireInt} reads it, or empty when the member is absent or {@code null}. */
    static OptionalInt optionalInt(JsonObject object, JsonMember member, Path file) {
        JsonElement element = object.get(member.memberName().value());
        return element == null || element.isJsonNull()
                ? OptionalInt.empty()
                : OptionalInt.of(requireInt(object, member, file));
    }

    /** The member as {@link #requireString} reads it, or empty when the member is absent or {@code null}. */
    static <T> Optional<T> optionalString(JsonObject object, JsonMember member, Function<String, T> fromText,
            Path file) {
        JsonElement element = object.get(member.memberName().value());
        return element == null || element.isJsonNull()
                ? Optional.empty()
                : Optional.of(requireString(object, member, fromText, file));
    }

    static JsonObject optionalObject(JsonObject object, JsonMember member, Path file) {
        JsonElement element = object.get(member.memberName().value());
        if (element == null || element.isJsonNull()) {
            return null;
        }
        return asObject(element, file);
    }

    /**
     * Accepts only the current schema, including inventories. A document of any other schema is rejected before
     * its model or owned paths can be used.
     */
    static void requireSupportedSchema(int schemaVersion, Path file) {
        if (schemaVersion != GenerationFiles.SCHEMA_VERSION) {
            throw new CodegenException(DiagnosticCode.SG602,
                "unsupported schemaVersion " + schemaVersion + " in " + file + "; expected "
                    + GenerationFiles.SCHEMA_VERSION);
        }
    }

    /**
     * The processor inventory {@code spelling} spells, rejecting one that no path can spell, such as one holding the
     * NUL character.
     */
    static Path processorInventory(String spelling, Path file) {
        try {
            return Path.of(spelling);
        } catch (InvalidPathException unspellable) {
            throw new CodegenException(DiagnosticCode.SG602,
                    "processor inventory '" + spelling + "' " + InventoryProblem.NO_PATH + " in " + file);
        }
    }

    /** The refusal of {@code claimed}, an inventory path that {@code file} holds, for {@code problem}. */
    private static CodegenException refusal(RelativePath claimed, InventoryProblem problem, Path file) {
        return new CodegenException(DiagnosticCode.SG602,
                "inventory path '" + claimed + "' " + problem + " in " + file);
    }

    /**
     * Rejects an inventory path that no path can spell, such as one holding the NUL character, one that is absolute
     * or has a root, as {@code \x} and {@code C:x} have on Windows, where resolving one against a directory can give
     * a path outside that directory, one that holds a {@code ..} segment, whether or not that segment leads out of its
     * root, and one that names its root itself, as {@code .} and the empty path do.
     */
    static void requireRelativeInventoryPath(RelativePath claimed, Path file) {
        Path candidate;
        try {
            candidate = claimed.toPath();
        } catch (InvalidPathException unspellable) {
            throw refusal(claimed, InventoryProblem.NO_PATH, file);
        }
        if (candidate.isAbsolute() || candidate.getRoot() != null) {
            throw refusal(claimed, InventoryProblem.NOT_RELATIVE, file);
        }
        for (Path segment : candidate) {
            if (segment.equals(PARENT)) {
                throw refusal(claimed, InventoryProblem.ESCAPES_ROOT, file);
            }
        }
        if (candidate.normalize().toString().isEmpty()) {
            throw refusal(claimed, InventoryProblem.NO_FILE, file);
        }
    }

    /**
     * Rejects an owned source whose file name is not a name followed by {@code .java}: every source a generation
     * owns is a Java source, and the type it declares is read from its path.
     */
    static void requireJavaSource(RelativePath claimed, Path file) {
        if (!claimed.isA(FileKind.JAVA_SOURCE)) {
            throw refusal(claimed, InventoryProblem.NO_JAVA_SOURCE, file);
        }
    }

    /** Writes the text each of {@code values} holds, as {@code text} gives it, in the order given. */
    static <T> void writeStringArray(JsonWriter writer, List<T> values, Function<T, String> text)
            throws IOException {
        writer.beginArray();
        for (T value : values) {
            writer.value(text.apply(value));
        }
        writer.endArray();
    }

    /** A copy of {@code values} in their order, that of their texts, for canonical serialization of identity lists. */
    static <T extends Comparable<T>> List<T> sortedCopy(List<T> values) {
        List<T> copy = new ArrayList<>(values);
        copy.sort(Comparator.naturalOrder());
        return copy;
    }
}
