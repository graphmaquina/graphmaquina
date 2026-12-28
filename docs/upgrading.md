# Upgrading

Each release since 2.0.5 replaced something applications wrote around a gap with a feature of the library. Read the
sections from the version after yours up to the one you move to: each says what a workaround looks like, what replaces
it, and what no longer compiles.

## Contents

- [2.0.11](#2011)
- [2.0.8](#208)
- [2.0.7](#207)
- [2.0.6](#206)
- [2.0.5](#205)

## 2.0.11

Names, diagnostic codes, colors, paths and the reasons of a refusal, which the library took and answered as a `String`,
have a type of their own, so a misspelled or a swapped one no longer compiles.

A name is a record of one `value` that prints as the text it holds, and is built from it, as in `new ActionName("pay")`.

The reasons a machine refuses a request for are the constants of an enum that implements `RejectionReason`, and each
annotated machine names its enum. A policy, a `Reject` and a guard give a constant, whose `text()` says it in words, and
a guard can give data with it, in a `RejectionDetail`.

The reason of a failure, as in `ActionOutcome.failed("...")`, is still text, and so are explanations and messages. The
logs and the diagrams still print the words of a refusal. In a
[structural snapshot](testing.md#goldens-and-structural-snapshots), the lines under `/policies/` now hold the name of
each declared constant instead of its words, so record your `.graph` files again. The first build needs no `clean`.

| If your code does this | Use this instead |
| --- | --- |
| A guard's name written as a text, in the application or in a test | The `NAME` of the guard's generated symbol, now a `GuardName`; the symbols of hooks and watch conditions have one too, a `HookName` and a `ConditionName` |
| A diagnostic code written as a text | The constant of `io.github.graphmaquina.diagnostic.DiagnosticCode` |
| A step of a cascade path, such as `Order/OrderStatus#o1`, taken apart | `CascadeStep.key()` and `CascadeStep.identityText()` |
| The reason of a policy, a `Reject` or a guard written as a text | A constant of the machine's enum: [give each machine an enum of reasons](#give-each-machine-an-enum-of-reasons) |
| A value written into the text of a refusal, such as a date | A `RejectionDetail`: [give a refusal its data](#give-a-refusal-its-data) |
| The text of a refusal compared, or turned into a constant with `valueOf` | `reason(Class)`: [read a refusal by type](#read-a-refusal-by-type) |
| A guard that rejects with the reason another machine gave, as in `GuardResult.reject(refused.reason())` | `reason(Class)`, and a constant of your own when it is empty: [check another machine from a guard](eligibility.md#check-another-machine-from-a-guard) |

### What no longer compiles

| Where | It was | It is |
| --- | --- | --- |
| `@GenerateGraphApi` | No elements | `reasons`, the enum of the machine's reasons, which every machine must name |
| `otherwise` of a generated `StatePolicy` and `reason` of a generated `Reject` | `String` | A constant of that enum |
| `GuardResult.reject(...)`, and the DSL's `statePolicy(state, ...)` and `reject(state, id, ...)` | `String` | A constant of an enum that implements `RejectionReason`; `GuardResult.reject` also takes a `RejectionDetail` |
| `reason()` of `GuardResult.Reject`, `Outcome.Rejected`, `Eligibility.Ineligible` and `FlowEntry.Rejected` | `String` | `RejectionReason` |
| The record patterns of those four, and a call of their constructors with every component | No detail | `detail`, an `Optional<RejectionDetail<?>>`, right after `reason` |
| `StatePolicy.otherwise()`, `reasonFor(id)` and the values of `rejectionReasons()` | `String` | `RejectionReason` |
| `PolicyOutline.otherwise()` and `rejections()` | The reasons, as texts | `rejected()`, the identifiers with a reason of their own; an outline holds no reasons |
| In `graphmaquina-test`: `hasReason` of a guard's result, a rejection and an ineligible answer, and `hasDefaultReason` and `rejects` of a policy | `String` | The constant, and the words as said below the table; `hasReason` of a failure still takes a text |
| The name the DSL takes in `action`, `asyncAction`, `guard`, `asyncGuard`, `afterCommit`, `afterCommitWith` and `when`, and the one the `create` of `ActionProbe`, `GuardProbe` and `HookProbe` takes | `String` | `ActionName`, `GuardName`, `HookName` or `ConditionName`, as in `.action(new ActionName("pay"), ...)` |
| The `NAME` of a guard's symbol; the guard of `GuardRef`, `Outcome.Rejected`, `Eligibility.Ineligible`, `FlowEntry.Rejected`, `AbortDetails`, `TransitionAbortedException`, `EligibilityCheckException` and `TransitionView` | `String` | `GuardName` |
| The action of `ActionRef`, `ActionRecord`, `TransitionRecord`, `AbortDetails`, `TransitionAbortedException` and `TransitionView` | `String` | `ActionName` |
| The hook of `HookRef` and `AfterCommitException` | `String` | `HookName` |
| The condition of `NamedCondition` | `String` | `ConditionName` |
| The states, identifiers and machines of `GraphView`, the views it holds and every record whose name ends in `Outline` | `String` | `StateName`, `TransitionName`, `MachineName` |
| `TransitionOutline.key()` | `String` | `EdgeKey` |
| `RecoveryView.kind()` and `failsOn()` | The names of classes | The classes |
| `cascadePath()` of `AbortDetails` and `TransitionAbortedException`, and `CascadeCycleException.route()` | `List<String>` | `List<CascadeStep>` |
| `InvalidGraphException.codes()` and `Problem.code()` | `String` | `DiagnosticCode` |
| The colors of `GraphvizTheme` | `String` | `Color`, which refuses what is not `#RRGGBB` or `#RRGGBBAA` |
| In `graphmaquina-test`: `hasActionNamed`, `hasActionsExactly`, `hasHookNamed`, `isRejectedByGuardNamed`, `JournalAssert.hasEntry`, `GuardExpectation`, `WatchRuleExpectation`, `TraceEvent` and `CallTrace.assertNamesExactly`, which takes the `name()` of each probe | `String` | The name types above |
| `hasCodesExactly` and `hasCascadePathExactly` | `String` | `DiagnosticCode` and `CascadeStep` |
| `GraphAssertionError.context()` and `property()`, and its constructors | `String` | `ViewContext` and `CheckedProperty` |
| The paths of `GraphSnapshot` and `GraphDiff.Change` | `String` | `SnapshotPath` |

- A test compares the words of a rejected outcome and of an ineligible answer with `hasExplanation(text)`. The assertions
  on a guard's result and on a policy have no such method: compare the constant, whose words are its `text()`. The
  default of a terminal state that declares no policy is no constant: compare its text, which
  `definition.policy(TicketState.DONE).otherwise().text()` answers. `hasDetail(detail)` compares the data a guard gave,
  on its result, on a rejected outcome and on an ineligible answer.
- A blank name in the DSL is refused when it is built, with `IllegalArgumentException`, so `build()` no longer reports
  `SG107`, and the code is gone.
- A guard's `NAME` is no longer a constant expression: it cannot be a `case` label nor the value of an annotation.
- Renamed: `PolicyView.rejections()` to `rejectionReasons()`, which answers the text of each reason by its identifier;
  `TransitionView.watch()` to `watchText()`; `WatchView.peerMachine()` to `peerEntity()`, which answers the entity's
  class; `GraphSnapshot.fields()` to `fieldTexts()`; and `expected()` and `actual()` of `GraphDiff.Change` to
  `expectedText()` and `actualText()`.

### What compiles and is now wrong

No error points at these three, so search for them first.

**A comparison with a text is always false.** `equals`, `contains`, `indexOf`, `Map.get` and the `assertEquals` of a test
library accept any object, so `codes().contains("SG105")`, `"hasTitle".equals(guard)`, `states().contains("PAID")` and
`"a ticket needs a title".equals(rejected.reason())` compile and never match. Compare constants, or names of the new
types, or the texts that the `value()` of a name answers.

**A text built from a constant prints its name.** `"refused: " + rejected.reason()` was
`refused: a ticket needs a title` and is now `refused: NO_TITLE`, and a logger that takes the reason as an argument prints
the same. A reason that the library words itself, such as that of a terminal state that declares no policy, still prints
its words. `rejected.explanation()` answers the words of either, in an `Optional` that is never empty for a refusal. The
classes that `kind()` and `failsOn()` of a `RecoveryView` answer print `class` before the name, which `getName()` answers.

**A value passed on as an object is no longer a text.** Whatever was a `String` and has a type now still fits a
`Map<String, Object>`, a response body or any parameter of type `Object`. A serializer writes a constant as it writes any
enum, so a `DiagnosticCode` written by its name is the text it was. It may write the rest, a reason that the library
words included, as objects, or fail on them. Pass the text:

- of a rejected outcome or an ineligible answer, its `explanation()`;
- of a rejection of the trail or a policy's reason, its `text()`;
- of a guard's result, the `text()` of its detail or, without one, of its reason;
- of a name, its `value()`, and of a class, its `getName()`;
- of anything else, such as a step of a cascade path, its `toString()`.

A `GraphView` written whole changes too, since it holds such values: write an object of your own with their texts.

### Give each machine an enum of reasons

The build stops at the first machine that names no enum, and reports only that one:

```text
[SG601] the machine com.example.tickets.Tickets names no enum of rejection reasons: write @GenerateGraphApi(reasons = ...) (at src/main/java/com/example/tickets/Tickets.java:7:1)
```

So search for every `@GenerateGraphApi`, and change them all before you build again.

A class of constants, the machine that names them and the guard that rejects with one looked like this:

```java
public final class TicketRefusals {
    public static final String SUBMIT_FIRST = "submit the ticket first";
    public static final String NO_TITLE = "a ticket needs a title";
}

// on the machine
@GenerateGraphApi
@TicketsGraph.StatePolicy(state = TicketState.OPEN, otherwise = TicketRefusals.SUBMIT_FIRST)

// in the guard
return GuardResult.reject(TicketRefusals.NO_TITLE);
```

The class becomes an enum that implements `io.github.graphmaquina.api.RejectionReason`, and the machine names it:

```java
public enum TicketRefusal implements RejectionReason {
    SUBMIT_FIRST("submit the ticket first"),
    NO_TITLE("a ticket needs a title");

    private final String text;

    TicketRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}

// on the machine
@GenerateGraphApi(reasons = TicketRefusal.class)
@TicketsGraph.StatePolicy(state = TicketState.OPEN, otherwise = TicketRefusal.SUBMIT_FIRST)

// in the guard
return GuardResult.reject(TicketRefusal.NO_TITLE);
```

- The method must be `text()` itself. An enum without it, or with a `getText()` in its place, compiles, and its refusals
  are worded by the names of the constants.
- A `text()` that answers null or a blank text compiles too. For a constant of a policy or a `Reject`, `SG103`, which the
  compilation reported, is now an `InvalidGraphException` thrown when the graph is built, for a set by its
  `builder(...)`; for a constant a guard rejects with, the guard fails when it runs.
- Several machines may name the same enum. A module that only declares such an enum needs `graphmaquina-core`, and neither
  the plugin nor the processor.

### Give a refusal its data

A guard that wrote a value into the text left the caller to parse it:

```java
return GuardResult.reject("the loan is not due until " + ctx.entity().dueAt());
```

Give the machine's enum a constant for the refusal, here `NOT_DUE` in `LoanRefusal`. The value goes in a record that
implements `RejectionDetail`, of the same package as `RejectionReason`, and names that constant. The guard rejects with
the record:

```java
public record DueLater(Instant dueAt) implements RejectionDetail<LoanRefusal> {

    @Override
    public LoanRefusal reason() {
        return LoanRefusal.NOT_DUE;
    }

    @Override
    public String text() {
        return "the loan is not due until " + dueAt;
    }
}

// in the guard
return GuardResult.reject(new DueLater(ctx.entity().dueAt()));
```

The caller reads the value by type, and `explanation()` still answers the words, those of the record:

```java
Optional<Instant> dueAt = rejected.detail(DueLater.class).map(DueLater::dueAt);
```

Use a record for data that belongs to one refusal. Data that is the same in every refusal, such as how many charge
attempts an order gets, goes in a field of the constant, and the text and the guard read it there:

```java
public enum OrderRefusal implements RejectionReason {
    CHARGE_ATTEMPTS_EXHAUSTED(3);

    private final int limit;

    OrderRefusal(int limit) {
        this.limit = limit;
    }

    public int limit() {
        return limit;
    }

    @Override
    public String text() {
        return "exhausted the " + limit + " charge attempts";
    }
}

// in the guard
return ctx.entity().paymentAttempts() < OrderRefusal.CHARGE_ATTEMPTS_EXHAUSTED.limit()
        ? GuardResult.pass() : GuardResult.reject(OrderRefusal.CHARGE_ATTEMPTS_EXHAUSTED);
```

The caller reads it from the constant:

```java
Optional<Integer> limit = rejected.reason(OrderRefusal.class).map(OrderRefusal::limit);
```

A constant is one object for the whole JVM, so never keep the data of one refusal in its fields: the next refusal would
overwrite it. [Refuse with data](guard-evidence.md#refuse-with-data) explains when to use each form.

### Read a refusal by type

When the reason was the name of a constant, the caller turned it back into one:

```java
TicketRefusal refusal = TicketRefusal.valueOf(rejected.reason());
```

`reason(Class)` answers the constant itself, on a rejected outcome, an ineligible answer and a rejection of the trail:

```java
Optional<TicketRefusal> refusal = rejected.reason(TicketRefusal.class);
```

It is empty for a constant of another enum, and for the refusals that the library words itself, on which `valueOf` threw:
from a terminal state that declares no policy, of a detached sub-machine and of a reserved exit. A `switch` expression
over the constant needs no `default`, as [refuse with data](guard-evidence.md#refuse-with-data) shows, and then stops
compiling when the enum gets a constant it does not handle.

## 2.0.8

| If your code does this | Use this instead |
| --- | --- |
| A self-loop with `allowsCycle` and an operation nobody may call, to ask whether something is allowed | A [gate](edge-kinds.md#a-gate-ask-a-permission-without-moving) and a `Check` for it |
| An edge the application promises never to call, so that a state another system writes is reachable | An [external edge](edge-kinds.md#an-external-edge-a-move-another-system-makes) |
| `Instant.now()` or an injected clock in guards and actions, or the time passed as the operation's input | [`ctx.now()`](guard-evidence.md#read-the-time-of-the-call) and the builder's `clock(InstantSource)` |
| A service's answer cached in the operation's input or a thread-local, so that two guards read it once | [`ctx.memo`](guard-evidence.md#read-evidence-once-per-request) with a `MemoKey` |
| `ctx.input(Type.class)` in a try block, or an `instanceof` on `ctx.input()`, in a guard shared by several operations | [`ctx.inputIfInstance(Type.class)`](guard-evidence.md#read-an-input-of-one-of-several-types) |
| The cause chain of a `TransitionAbortedException` searched for what a guard threw | `guardFailure()`, or the guard's [`propagates`](guard-evidence.md#when-reading-the-evidence-fails) so the call throws it itself |
| The cause chain searched for an `UninitializedStateException` | `uninitializedState()`, as [runtime exceptions](runtime-exceptions.md) lists |
| A `switch` over the identifier that calls the facade's operations or checks | The facade's `execute(entity, id)` and `eligibility(entity, id)`, as the [graph model](graph-model.md#operations-and-internal-edges) says |
| `outcome.status() == OutcomeStatus.APPLIED` | `outcome.isApplied()` |
| The rejections of a `NoneAdmitted` searched for a guard's refusal | `refusedByGuard()`, as [choices](choices.md#check-a-choice) shows |
| One `StatePolicy` per state, all with the same reason | One `StatePolicy(state = {A, B}, otherwise = ...)` |
| A dependency's jar unzipped to read its `exports.json` | The [`listStateGraphExports` task or the `list-exports` goal](cross-module-composition.md#see-what-a-dependency-exports) |

What no longer compiles or builds:

- `recordTrail(InstantSource)` is removed from the machine builder and from the generated set builder: call
  `clock(InstantSource)` and `recordTrail()`.
- `GuardContext` declares `now()` and `memo(key, supplier)`, and `TransitionContext` declares `now()`: a class of yours
  that implements either context, such as a fake in a unit test, implements them.
- Every facade inherits `execute(entity, transition)` and `eligibility(entity, transition)` from `Machine`: a facade
  method with one of those signatures is `SG504`.
- `Transition` gains `gate` and `external`, `StatePolicy.state` is an array, and `GraphGuard` gains `propagates`; an
  annotation that names one state still compiles.

## 2.0.7

| If your code does this | Use this instead |
| --- | --- |
| A guard's name repeated as a string literal | The `NAME` constant of the guard's generated symbol |
| Automatic edges kept manual, or guarded by a flag, so they run only when the application asks | `automaticChain = AutomaticChain.ON_ADVANCE` and `advance(entity)`, as [chain only on advance](automatic-transitions.md#chain-only-on-advance) says |
| Operations called one after the other, or their guards repeated in an `if`, to run the edge the data means | A [choice](choices.md) |
| Another machine's guards repeated in a guard, to admit an edge only while that machine would admit an operation | A [check started from the guard](eligibility.md#check-another-machine-from-a-guard) |

## 2.0.6

| If your code does this | Use this instead |
| --- | --- |
| A graph built with stand-in collaborators only to inspect or draw it | The companion's `structure()`, which takes none |
| A main method of your own that writes a machine's DOT | The `exportStateGraphDot` task or the `export-dot` goal, as [export from the command line](graph-inspection.md#export-from-the-command-line) says |
| The DOT text rewritten to change its colors | A [`GraphvizTheme`](graph-inspection.md#change-the-colors) |

A facade method that clashes with the companion's `structure()` is refused.

## 2.0.5

| If your code does this | Use this instead |
| --- | --- |
| No `import module` declaration in the sources the generator reads | `import module` of a JDK module, whose types the generator resolves, as [build troubleshooting](build-troubleshooting.md) says |

---

Next: [Migrate a machine from another library](migrate-from-another-library.md). Back to the [documentation index](README.md).
