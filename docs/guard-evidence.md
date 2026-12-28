# Guard evidence: time, shared reads, typed input, refusals and failures

A guard decides from evidence: the entity, the operation's input, the time, an answer of another service. This page
covers what the guard context offers for each, how a refusal hands the caller the data it was decided on, and what the
caller receives when reading the evidence fails. Every block of code comes from the loan machine of
[gates and external edges](edge-kinds.md), whose extension gate reads the due date and the book's reservations.

## Contents

- [Read the time of the call](#read-the-time-of-the-call)
- [Read evidence once per request](#read-evidence-once-per-request)
- [Read an input of one of several types](#read-an-input-of-one-of-several-types)
- [Refuse with data](#refuse-with-data)
- [When reading the evidence fails](#when-reading-the-evidence-fails)
- [Move a check that does I/O into a guard](#move-a-check-that-does-io-into-a-guard)

## Read the time of the call

`ctx.now()` answers the instant of the call on the machine's clock, `InstantSource.system()` unless the builder was
given another one with `clock(InstantSource)`. The clock is read the first time a context of the request asks, and every
later `now()` of the same request answers that instant: the guards and actions of one call, the steps it cascades to and
the checks its guards start all decide at one moment, so two guards never disagree about whether a deadline passed. A
check of its own, a choice check for all its candidates, a watch reaction and each automatic attempt read the clock
again, and a request that never asks reads no clock. The
[loan's guards](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/loan/LoanGuards.java) compare it
with the due date, and this one refuses with a constant of `LoanRefusal`, the enum of the machine's reasons:

```java
@GraphGuard
public GuardResult beforeDue(GuardContext<Loan, LoanStatus, LoanTransition> ctx) {
    return ctx.now().isBefore(ctx.entity().dueAt())
            ? GuardResult.pass() : GuardResult.reject(LoanRefusal.PAST_DUE);
}
```

`TransitionContext.now()` answers the same instant to an action. A test hands the set a clock it controls, as the
[loan's flow test](../graphmaquina-example/src/test/java/io/github/graphmaquina/example/loan/LoanFlowTest.java) does to
put a loan past its due date:

```java
return LoanMachinesRuntime.builder(new LoanGuards(reservations)).clock(InstantSource.fixed(now)).build();
```

The trail of a call, when the machine records one, is read on the same clock, as [the call's flow](call-flow.md) says.
Anything but an Error that the clock throws, and a null instant, refused with a `NullPointerException`, is thrown by
`now()` to the guard or action that asked, which fails as it does when it throws that itself.

## Read evidence once per request

The extension gate has two guards that need the book's reservations: one refuses while a reader waits for the book, the
other while a course holds it. Each could call the reservations service; `ctx.memo(key, supplier)` makes them share one
answer. The first guard of the request that asks for the key about an entity computes the value with the supplier;
every later guard of the request that asks about the same entity gets the same value back. The
[loan's guards](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/loan/LoanGuards.java) declare the
key once, as a constant:

```java
public static final MemoKey<ReservationSummary> RESERVATIONS = MemoKey.named("reservations");
```

```java
private ReservationSummary summary(GuardContext<Loan, LoanStatus, LoanTransition> ctx) {
    return ctx.memo(RESERVATIONS, () -> reservations.summaryFor(ctx.entity().id()));
}
```

- **One request.** A request is one call, an operation, an `execute`, a choice or an attempt, with the steps it cascades
  to and the checks its guards start, or one check. A choice check is one request for all its candidates, so evidence
  that several candidates share is read once, as [choices](choices.md) recommend. Two calls compute the value twice.
- **One value per entity.** Each entity the request decides about keeps values of its own, told apart by machine and
  identity as the engine tells entities apart: the steps of a `cascadeAll` over a collection, and a check a guard starts
  for another entity, each compute their own, so a constant key, like the loan's, keeps evidence about the entity.
- **Keys by reference.** Two `MemoKey` instances are two keys even when they share a name, which is for messages only.
- **Failures keep nothing.** A supplier that throws is the guard throwing, and a supplier that answers null aborts the
  call, or fails the check, as a guard that returns null does; neither keeps a value.
- **The calling thread only.** Like the rest of the guard context, `memo` works only on the thread that called the
  guard's `test()` and only while the call runs.

## Read an input of one of several types

`ctx.input(Type.class)` reads the operation's input and throws `ClassCastException` when it is of another type. A guard
that serves operations with inputs of different types reads the one it knows with `ctx.inputIfInstance(Type.class)`,
which answers the input when it is an instance of the type and is empty otherwise, without throwing. Both refuse a
primitive class token; use its wrapper class. Actions have the same two methods on `TransitionContext`.

## Refuse with data

A guard refuses with a constant of the machine's enum of reasons, and often the constant is all the caller needs. When
the caller also needs a value, such as a limit or a date, the place for it depends on whether it is the same in every
refusal.

**A value that never changes goes in a field of the constant.** The shop's
[OrderRefusal](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/order/OrderRefusal.java) has a
constant for an order that used up its charge attempts, `CHARGE_ATTEMPTS_EXHAUSTED`, which holds the limit, 3, in a field
beside its text. The guard compares the order's attempts with the constant's `limit()`, the text is built from the same
number, and the caller reads it with the same `limit()`, so the three cannot disagree.
[Give a refusal its data](upgrading.md#give-a-refusal-its-data) has the code of such an enum, with its `text()`.

**A value of the moment goes in a record made for the refusal.** A constant is one object for the whole JVM: every
refusal of every entity shares it, so a date written into one of its fields would be overwritten by the next refusal,
perhaps before the caller read it. Put the value in a record that implements `RejectionDetail`, the detail of the
refusal. The loan's
[DueLater](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/loan/DueLater.java) is a record of
one `Instant`, `dueAt`, that implements `RejectionDetail<LoanRefusal>`: its `reason()` answers the constant it goes with,
and its `text()` the words of this refusal. A detail that declares no `text()` takes that of its constant:

```java
@Override
public LoanRefusal reason() {
    return LoanRefusal.NOT_DUE;
}

@Override
public String text() {
    return "the loan is not due until " + dueAt;
}
```

The guard rejects with the detail instead of the constant, as one of the
[loan's guards](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/loan/LoanGuards.java) does:

```java
@GraphGuard
public GuardResult pastDue(GuardContext<Loan, LoanStatus, LoanTransition> ctx) {
    return ctx.now().isAfter(ctx.entity().dueAt())
            ? GuardResult.pass() : GuardResult.reject(new DueLater(ctx.entity().dueAt()));
}
```

A detail is a record because it is read after the guard ended: the outcome, the call's flow and the logs hold it or its
words, and what they say must not change with the entity. So give it values, such as a date, an amount or an id, and not
the entity. The library does not check that it is a record. A detail whose `reason()` is null, or whose `text()` is null
or blank, is refused as it is given, so the guard fails as one that throws.

A refusal is read by type. The
[loan's flow test](../graphmaquina-example/src/test/java/io/github/graphmaquina/example/loan/LoanFlowTest.java) asks to
mark a loan overdue before its date, and reads the constant, the date and the words of the refusal:

```java
assertEquals(Optional.of(LoanRefusal.NOT_DUE), refused.reason(LoanRefusal.class));
assertEquals(Optional.of(DUE), refused.detail(DueLater.class).map(DueLater::dueAt));
assertEquals(Optional.of("the loan is not due until 2026-12-01T00:00:00Z"), refused.explanation());
```

`reason(Class)` is empty when the reason is of another enum or the library words it itself, as for a terminal state that
declares no policy, and `detail(Class)` when the refusal has no detail of that type. An ineligible answer reads the same
way, and so does a rejection in the call's trail, whose words are its `text()`. A `switch` expression over the constant
decides without comparing a text, and stops compiling when the enum gets a constant it does not handle:

```java
private Advice adviceOnExtending(Loan loan) {
    LoanRefusal refusal = machines.loans().canRequestExtension(loan).asIneligible().orElseThrow()
            .reason(LoanRefusal.class).orElseThrow();
    return switch (refusal) {
        case READER_WAITING, HELD_FOR_COURSE, BORROWED, NOT_DUE -> Advice.KEEP_UNTIL_DUE;
        case PAST_DUE, OVERDUE -> Advice.RETURN_NOW;
        case CLOSED -> Advice.NOTHING_TO_DO;
    };
}
```

The last `orElseThrow()` never throws here because every reason of the loan machine is a `LoanRefusal`: its closed states
declare a policy too, and its guards reject with no other enum. Where that does not hold, handle the empty case.

## When reading the evidence fails

A guard that throws, or completes its stage with a failure, aborts the call: the caller receives a
`TransitionAbortedException` in phase `GUARD`, or, from a check, an `EligibilityCheckException`. Both answer
`guardFailure()` with what the guard threw, and `TransitionAbortedException.guard()` names the guard. The engine's own
reasons, such as a null verdict, a timed-out stage or an interrupted wait, carry no guard failure, so `guardFailure()`
is empty for them. [Runtime exceptions](runtime-exceptions.md) lists both accessors and `uninitializedState()`, which
finds a null state the same way.

When the caller should handle the service's failure itself, the guard declares the types it propagates. The
[loan's reservation guards](../graphmaquina-example/src/main/java/io/github/graphmaquina/example/loan/LoanGuards.java)
declare `ReservationsUnavailable`:

```java
@GraphGuard(propagates = ReservationsUnavailable.class)
public GuardResult noWaitingReader(GuardContext<Loan, LoanStatus, LoanTransition> ctx) {
    return summary(ctx).waitingReaders() == 0
            ? GuardResult.pass() : GuardResult.reject(LoanRefusal.READER_WAITING);
}
```

The DSL takes the same list as the third argument of `guard` and `asyncGuard`. When the guard of the root step throws an
instance of a declared type, the call throws that very throwable instead of the abort, once its observers heard of the
failure and its unit of work was discarded, and so does a check. This holds for the calls the application makes, an
operation, `execute`, a choice, `reevaluate` and the attempt `advance(entity)` makes itself, and for checks. The
attempts an automatic chain makes after a commit and watch reactions still never throw to the caller, and a guard of a
step reached by a cascade still aborts the root, whose `guardFailure()` gives what that guard threw. A guard may not
propagate a type that `failsOn` may not list either, such as `Exception`, `RuntimeException` or an `Error`: the build
refuses it as `SG302`.

## Move a check that does I/O into a guard

An application that asks a service before it calls an operation, and refuses the call itself when the service says no,
keeps a rule outside the graph: checks, choices and [eligibility](eligibility.md) answers do not see it, and the call
and the check can disagree. Move the read into a guard of the edge:

1. Write a guard that reads the service, and keep what several guards need with `ctx.memo`.
2. Declare the service's failure in `propagates` when the caller handles it, so the call throws it as it did before.
3. Ask a check, or declare a gate when the question is a permission that moves nothing, instead of calling the service
   before the operation.

---

Next: [Handle transition outcomes](outcomes.md). Back to the [documentation index](README.md).
