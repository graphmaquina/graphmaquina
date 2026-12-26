package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/**
 * Reads the header of a type of the classpath from its element, for {@link ClasspathDeclarations}; the types it names
 * are read through {@link MirrorTypeUses}. {@link SourceHeaders} reads the header of an original source.
 */
final class BinaryHeaders {

    private BinaryHeaders() {
    }

    /** The header of {@code element}; every type its header names is added to {@code referenced}. */
    static TypeHeader header(TypeElement element, Set<TypeElement> referenced) {
        List<TypeParameterName> typeParameters = typeParameterNames(element.getTypeParameters());
        List<TypeUse> supertypes = new ArrayList<>();
        if (element.getSuperclass().getKind() == TypeKind.DECLARED) {
            supertypes.add(MirrorTypeUses.use(element.getSuperclass(), referenced));
        }
        for (TypeMirror implemented : element.getInterfaces()) {
            supertypes.add(MirrorTypeUses.use(implemented, referenced));
        }
        List<TypeHeader.Member> members = new ArrayList<>();
        List<MemberName> constants = new ArrayList<>();
        for (Element enclosed : element.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM_CONSTANT) {
                constants.add(name(enclosed));
            } else if (enclosed.getKind() == ElementKind.FIELD) {
                members.add(field((VariableElement) enclosed, referenced));
            } else if (enclosed.getKind() == ElementKind.METHOD) {
                members.add(method((ExecutableElement) enclosed, referenced));
            }
        }
        return new TypeHeader(name(element), element.getKind(),
                element.getModifiers(), typeParameters, supertypes, members, markers(element, referenced), List.of(),
                constants, TypeHeader.Scope.BINARY, Optional.empty());
    }

    private static TypeName name(TypeElement type) {
        return new TypeName(type.getQualifiedName().toString());
    }

    private static MemberName name(Element member) {
        return new MemberName(member.getSimpleName().toString());
    }

    private static TypeHeader.Member method(ExecutableElement method, Set<TypeElement> referenced) {
        List<TypeParameterName> typeParameters = typeParameterNames(method.getTypeParameters());
        List<TypeUse> parameterTypes = new ArrayList<>();
        for (VariableElement parameter : method.getParameters()) {
            parameterTypes.add(MirrorTypeUses.use(parameter.asType(), referenced));
        }
        return new TypeHeader.Member(name(method), ElementKind.METHOD,
                method.getModifiers(), typeParameters, parameterTypes,
                MirrorTypeUses.use(method.getReturnType(), referenced), markers(method, referenced), Optional.empty());
    }

    /** The simple names of the type parameters a type or a method declares, in declaration order. */
    private static List<TypeParameterName> typeParameterNames(List<? extends TypeParameterElement> parameters) {
        List<TypeParameterName> names = new ArrayList<>();
        for (TypeParameterElement parameter : parameters) {
            names.add(new TypeParameterName(parameter.getSimpleName().toString()));
        }
        return names;
    }

    private static TypeHeader.Member field(VariableElement field, Set<TypeElement> referenced) {
        return new TypeHeader.Member(name(field), ElementKind.FIELD,
                field.getModifiers(), List.of(), List.of(), MirrorTypeUses.use(field.asType(), referenced),
                markers(field, referenced), Optional.empty());
    }

    private static List<TypeHeader.Marker> markers(Element element, Set<TypeElement> referenced) {
        List<TypeHeader.Marker> markers = new ArrayList<>();
        for (AnnotationMirror annotation : element.getAnnotationMirrors()) {
            List<SpelledName> classLiterals = new ArrayList<>();
            for (AnnotationValue value : annotation.getElementValues().values()) {
                classLiterals(value, classLiterals);
            }
            TypeElement annotationType = (TypeElement) annotation.getAnnotationType().asElement();
            referenced.add(annotationType);
            markers.add(new TypeHeader.Marker(SpelledName.of(name(annotationType)), classLiterals,
                    Optional.empty()));
        }
        return markers;
    }

    private static void classLiterals(AnnotationValue value, List<SpelledName> classLiterals) {
        Object raw = value.getValue();
        if (raw instanceof TypeMirror mirror) {
            classLiterals.add(MirrorTypeUses.spelled(mirror));
        } else if (raw instanceof List<?> elements) {
            for (Object element : elements) {
                if (element instanceof AnnotationValue nested) {
                    classLiterals(nested, classLiterals);
                }
            }
        }
    }
}
