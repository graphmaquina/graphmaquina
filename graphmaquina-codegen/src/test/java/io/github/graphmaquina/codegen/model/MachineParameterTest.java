package io.github.graphmaquina.codegen.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.Machine;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class MachineParameterTest {

    @Test
    void namesEachTypeParameterOfAMachineByItsPlaceAndItsWord() {
        TypeVariable<?>[] declared = Machine.class.getTypeParameters();

        assertEquals(List.of("E", "S", "T"), Arrays.stream(MachineParameter.values())
                .map((MachineParameter parameter) -> declared[parameter.position()].getName()).toList());
        assertEquals(declared.length, MachineParameter.values().length);
        assertEquals(List.of("entity", "state", "transition"),
                Arrays.stream(MachineParameter.values()).map(MachineParameter::toString).toList());
    }
}
