package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.processor.model.ElementNames;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;

/** A member and the type that declares it, which a diagnostic names as {@code <type>.<member>}. */
record OwnedMember(TypeName owner, MemberName name) {

    /** The declaration {@code method}. */
    static OwnedMember of(ExecutableElement method) {
        return new OwnedMember(ElementNames.type((TypeElement) method.getEnclosingElement()),
                ElementNames.member(method));
    }

    /** The declaration {@code candidate} names. */
    static OwnedMember of(MemberDescriptor candidate) {
        return new OwnedMember(candidate.declaringType(), candidate.name());
    }

    /** The field or the getter {@code property} was read from. */
    static OwnedMember of(PropertyDescriptor property) {
        return new OwnedMember(property.declaringType(), property.declarationName());
    }

    @Override
    public String toString() {
        return owner + "." + name;
    }
}
