package io.github.graphmaquina.codegen.internal;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;
import lombok.NonNull;

/** The pieces of a Java source and of its documentation comments, each written from what it names. */
public final class JavaSyntax {

    private JavaSyntax() {
    }

    /** The declaration of the package {@code packageName}, a named one. */
    public static String renderPackage(@NonNull PackageName packageName) {
        return "package " + packageName + ";";
    }

    /** The single-type import of {@code type}. */
    public static String renderImport(@NonNull TypeName type) {
        return "import " + type + ";";
    }

    /** {@code modifiers}, in the order given, each followed by a space. */
    public static String renderModifiers(@NonNull Modifier... modifiers) {
        return Stream.of(modifiers).map((Modifier modifier) -> modifier + " ").collect(Collectors.joining());
    }

    /** The class literal of {@code type}. */
    public static String renderClassLiteral(@NonNull TypeName type) {
        return renderClassLiteral(SpelledName.of(type));
    }

    /** The class literal of the type {@code spelled} names where it is written. */
    public static String renderClassLiteral(@NonNull SpelledName spelled) {
        return spelled + ".class";
    }

    /** {@code constant} by the qualified name of its enum. */
    public static String renderConstant(@NonNull Enum<?> constant) {
        return TypeName.of(constant.getDeclaringClass()) + "." + constant.name();
    }

    /** {@code constants} as the value of an annotation: one on its own, any other number of them inside braces. */
    public static String renderConstants(@NonNull List<? extends Enum<?>> constants) {
        return constants.size() == 1 ? renderConstant(constants.get(0))
                : constants.stream().map(JavaSyntax::renderConstant).collect(Collectors.joining(", ", "{", "}"));
    }

    /** A link of a documentation comment to {@code type}. */
    public static String renderLink(@NonNull TypeName type) {
        return renderLink(SpelledName.of(type));
    }

    /** A link of a documentation comment to the type {@code spelled} names where it is written. */
    public static String renderLink(@NonNull SpelledName spelled) {
        return renderLinkTo(spelled.value());
    }

    /** A link of a documentation comment to the member {@code member} of {@code host}. */
    public static String renderLink(@NonNull TypeName host, @NonNull MemberName member) {
        return renderLinkTo(host + "#" + member);
    }

    private static String renderLinkTo(String expression) {
        return "{@link " + expression + "}";
    }

    /** {@code name} as code of a documentation comment. */
    public static String renderCode(@NonNull MemberName name) {
        return renderCode(name.value());
    }

    /** {@code name} as code of a documentation comment. */
    public static String renderCode(@NonNull SimpleName name) {
        return renderCode(name.value());
    }

    /** {@code expression}, any Java that is no single name, as code of a documentation comment. */
    public static String renderCode(@NonNull String expression) {
        return "{@code " + expression + "}";
    }

    /** The Unicode escape of {@code unit}, which javac reads in any encoding. */
    public static String escapeUnit(char unit) {
        return String.format(Locale.ROOT, "\\u%04x", (int) unit);
    }
}
