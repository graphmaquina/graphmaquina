package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.TransitionGuard;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The holders of a scope release what they claimed with stores before their finally makes any call or allocation, on
 * both ways out of the try: the copy of the finally that follows the try and the handler of any throwable. A
 * StackOverflowError that strikes the release can then not leave the thread's cell claimed, nor a guard count changed.
 * The overflow sweeps of {@link ReentrancyOverflowTest} show it only when an overflow happens to strike there; the
 * bytecode that {@code javap -c -p} prints shows it every time. Each {@link Holder} is a method, the call its try
 * makes, and the fields its release stores.
 */
class ReentrancyReleaseTest {

    private static final Pattern ANY_HANDLER = Pattern.compile("\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+any");
    /** The call that reads the identity of an entity. */
    private static final Member REF_OF = new Member(DefaultStateMachine.class, MethodName.REF_OF);

    /** An instruction: its offset, and its mnemonic followed by javap's comment on its operands, if any. */
    private record Instruction(int offset, String text) {

        /** Whether it calls, allocates or throws, where a StackOverflowError or an OutOfMemoryError can strike. */
        boolean callsAllocatesOrThrows() {
            return Javap.callsOrAllocates(text) || text.startsWith("athrow");
        }

        /** Whether its operands are {@code member}, in the listing of {@code reader}. */
        boolean names(Member member, Class<?> reader) {
            return text.endsWith(" " + member.in(reader));
        }
    }

    /** A field or a method of a class. */
    private record Member(Class<?> owner, String nameText) {

        Member(Class<?> owner, MethodName method) {
            this(owner, method.value());
        }

        /** How javap names it in the listing of {@code reader}: without its class, when that is {@code reader}. */
        String in(Class<?> reader) {
            return owner == reader ? nameText : owner.getName().replace('.', '/') + "." + nameText;
        }
    }

    /** A field that a release stores. */
    @RequiredArgsConstructor
    private enum Stored {
        ACTIVE(new Member(Reentrancy.Cell.class, "active")),
        TOP(new Member(Reentrancy.Cell.class, "top")),
        GUARDS(new Member(UnitOfWork.class, "guards"));

        private final Member field;

        /** Whether {@code instruction}, of the listing of {@code reader}, stores it. */
        boolean isStoredBy(Instruction instruction, Class<?> reader) {
            return instruction.text().startsWith("putfield ") && instruction.names(field, reader);
        }
    }

    /** A method whose finally releases a scope: its class, the call its try makes and what the release stores. */
    private enum Holder {
        ADMITTED(Checks.class, MethodName.ADMITTED.declaration(), new Member(Steps.class, MethodName.ADMIT),
                Stored.ACTIVE, Stored.TOP),
        STEP_AND_COMMIT(RootCall.class, MethodName.STEP_AND_COMMIT.declaration(),
                new Member(Function.class, MethodName.APPLY), Stored.ACTIVE, Stored.TOP),
        SYNC_VERDICT(Steps.class, MethodName.SYNC_VERDICT.declaration(),
                new Member(TransitionGuard.class, MethodName.TEST), Stored.GUARDS),
        CHECK(Checks.class, MethodName.CHECK.declaration(), new Member(Checks.class, MethodName.ADMITTED),
                Stored.GUARDS),
        REQUIRE_CHECK_MAY_START(Reentrancy.class, MethodName.REQUIRE_CHECK_MAY_START.declaration(), REF_OF,
                Stored.GUARDS),
        STATE_OF(DefaultPeerView.class, MethodName.STATE_OF.declaration(), REF_OF, Stored.GUARDS),
        COMMITTED_STATE_OF(committedPeerView(), MethodName.STATE_OF.declaration(), REF_OF, Stored.GUARDS),
        CASCADE_BY_KEY(DefaultTransitionContext.class, MethodName.CASCADE.declaration(MachineKey.class),
                new Member(Cascades.class, MethodName.CASCADE), Stored.GUARDS),
        CASCADE_ALL_BY_KEY(DefaultTransitionContext.class, MethodName.CASCADE_ALL.declaration(MachineKey.class),
                new Member(Cascades.class, MethodName.CASCADE_ALL), Stored.GUARDS),
        CASCADE_BY_CLASS(DefaultTransitionContext.class, MethodName.CASCADE.declaration(Class.class),
                new Member(Transaction.class, MethodName.CASCADE_KEY_FOR), Stored.GUARDS),
        CASCADE_ALL_BY_CLASS(DefaultTransitionContext.class, MethodName.CASCADE_ALL.declaration(Class.class),
                new Member(Cascades.class, MethodName.CASCADE_ALL), Stored.GUARDS);

        private final Class<?> type;
        /** The method's name and an opening parenthesis, then the type of its first parameter for an overload. */
        private final String declarationText;
        private final Member call;
        private final List<Stored> stored;

        Holder(Class<?> type, String declarationText, Member call, Stored... stored) {
            this.type = type;
            this.declarationText = declarationText;
            this.call = call;
            this.stored = List.of(stored);
        }

        /** The class of the view that a watch condition gets, which is private. */
        private static Class<?> committedPeerView() {
            return Stream.of(DefaultPeerView.class.getDeclaredClasses()).filter(PeerView.class::isAssignableFrom)
                    .findFirst().orElseThrow();
        }

        @Override
        public String toString() {
            return type.getName().substring(type.getPackageName().length() + 1) + "." + declarationText;
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource
    void theReleaseStoresBeforeItCallsOnBothWaysOut(Holder holder) throws Exception {
        List<Instruction> code = new ArrayList<>();
        List<int[]> handlers = new ArrayList<>();
        parse(Javap.code(holder.type), holder.declarationText, code, handlers);
        int offset = code.stream().filter((Instruction each) -> each.names(holder.call, holder.type)).findFirst()
                .orElseThrow(() -> new AssertionError(holder + " no longer calls " + holder.call)).offset();
        int[] release = handlers.stream().filter((int[] row) -> row[0] <= offset && offset < row[1]).findFirst()
                .orElseThrow(() -> new AssertionError("no finally covers " + holder.call + " in " + holder));
        assertEquals(holder.stored, storedBeforeTheFirstCall(code, release[1], holder), "after the try of " + holder);
        assertEquals(holder.stored, storedBeforeTheFirstCall(code, release[2], holder), "in the handler of " + holder);
    }

    /** Which fields of {@code holder}, in their order, the instructions from {@code start} store before one calls. */
    private static List<Stored> storedBeforeTheFirstCall(List<Instruction> code, int start, Holder holder) {
        List<Stored> stored = new ArrayList<>();
        for (Instruction instruction : code) {
            if (instruction.offset() < start) {
                continue;
            }
            if (instruction.callsAllocatesOrThrows()) {
                break;
            }
            holder.stored.stream().filter((Stored field) -> field.isStoredBy(instruction, holder.type))
                    .forEach(stored::add);
        }
        return holder.stored.stream().filter(stored::contains).toList();
    }

    /**
     * The line that declares the only method whose declaration holds {@code declarationText}, as the listing indents a
     * member.
     */
    private static int declarationOf(List<String> lines, String declarationText) {
        List<Integer> declarations = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.startsWith("  ") && !line.startsWith("   ") && line.contains(" " + declarationText)) {
                declarations.add(index);
            }
        }
        assertEquals(1, declarations.size(), "methods named " + declarationText);
        return declarations.get(0);
    }

    /**
     * Adds the instructions of the only method declared by {@code declarationText} to {@code code}, and its finally
     * rows to {@code any}.
     */
    private static void parse(List<String> lines, String declarationText, List<Instruction> code, List<int[]> any) {
        for (int index = declarationOf(lines, declarationText) + 1;
                index < lines.size() && !lines.get(index).isEmpty(); index++) {
            Matcher instruction = Javap.INSTRUCTION.matcher(lines.get(index));
            Matcher handler = ANY_HANDLER.matcher(lines.get(index));
            if (handler.matches()) {
                any.add(new int[] {Integer.parseInt(handler.group(1)), Integer.parseInt(handler.group(2)),
                    Integer.parseInt(handler.group(3))});
            } else if (instruction.matches()) {
                code.add(new Instruction(Integer.parseInt(instruction.group(1)),
                        instruction.group(2) + named(instruction.group(3))));
            }
        }
        assertTrue(!code.isEmpty(), "no code for " + declarationText);
    }

    /** What javap's comment on an instruction's operands names, without its kind and descriptor, after a space. */
    private static String named(String operands) {
        int comment = operands.indexOf("// ");
        if (comment < 0) {
            return "";
        }
        String member = operands.substring(comment + 3);
        member = member.substring(member.indexOf(' ') + 1);
        int descriptor = member.indexOf(':');
        return " " + (descriptor < 0 ? member : member.substring(0, descriptor));
    }
}
