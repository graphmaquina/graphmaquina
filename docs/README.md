# GraphMaquina documentation

GraphMaquina builds typed, graph-based state machines for Java 21. You declare the transitions your domain allows
as identified edges, the build generates a typed vocabulary and validates the whole graph before the application
runs, and an in-process runtime executes each call against the entities you supply.

These pages document the latest GraphMaquina version, the API this repository builds. Read them in the order below the first
time; each page links the next one in that order.

## Contents

- [Start here](#start-here)
- [Model your domain](#model-your-domain)
- [Asynchronous work](#asynchronous-work)
- [Several machines](#several-machines)
- [After the commit](#after-the-commit)
- [Observe and debug](#observe-and-debug)
- [Test your machines](#test-your-machines)
- [Migrate an existing machine](#migrate-an-existing-machine)
- [Build tooling reference](#build-tooling-reference)
- [Find a feature](#find-a-feature)
- [Illustrations](#illustrations)

## Start here

| Page | What it covers |
| --- | --- |
| [Overview](guide.md) | What GraphMaquina provides, the visual guide, requirements and artifacts |
| [Install and configure the build](installation.md) | Gradle and Maven configuration, Lombok, test source sets, multi-module builds |
| [Quickstart](quickstart.md) | A complete, runnable ticket machine and its first JUnit test |
| [Code generation and IDE setup](generation.md) | What the generator writes before javac runs, the first build and the IDE workflow |

## Model your domain

| Page | What it covers |
| --- | --- |
| [Graphs, annotations and bindings](graph-model.md) | Edges, identity, self-loops, guards, policies, structural rules, operations, markers, generated names, signatures |
| [Actions, guards and failure routes](actions-and-failures.md) | Action and guard contexts, operation input, domain failures, `failsOn`, recovery rules by failure kind |
| [Guard evidence: time, shared reads, typed input, refusals and failures](guard-evidence.md) | `ctx.now()` and the clock, `ctx.memo`, `inputIfInstance`, a refusal's data, a guard's failures, `guardFailure()` and `propagates` |
| [Handle transition outcomes](outcomes.md) | The four outcome variants, status and code, records, journals, reactions and failed calls |
| [Check an operation before you call it](eligibility.md) | Whether an operation would be admitted now, and why not, through a facade or the DSL, without running it |
| [Choose the first admitted transition](choices.md) | One call that runs the first of several identifiers that is admitted, with the caller's input, what it returns, its check and its rules |
| [Gates and external edges](edge-kinds.md) | Self-loops only a check asks, edges another system takes, their rules, the DSL, diagrams and tests |
| [Programmatic DSL](dsl.md) | Building a graph and a machine without annotations |
| [Automatic transitions](automatic-transitions.md) | Edges the machine takes on its own after a commit, their order, `advance`, continuing failure routes, the limit and what the caller sees |

## Asynchronous work

| Page | What it covers |
| --- | --- |
| [Asynchronous work and timeouts](async.md) | Asynchronous actions and guards, `machine.async`, a runnable async example, reading the future |
| [Deadlines, cancellation and executors](async-deadlines.md) | Root and edge deadlines, timeouts and late completion, contexts in callbacks, executors, async tests |

## Several machines

| Page | What it covers |
| --- | --- |
| [Machine sets, cascades and watches](coordination.md) | Generated machine sets, peer views, cascades in one unit of work, watches after a peer commits |
| [Dependency injection](dependency-injection.md) | One set per application, by hand, with Spring or with CDI, closed at shutdown, and one clock for the set |
| [Compose machines](composition.md) | Sub-machines: binding a machine to a state, parent lookups, starts, exits, interruptions, reuse |
| [Compose machines across modules and JARs](cross-module-composition.md) | Watches and sub-machines over a machine of another module or jar: what the producer publishes, lookups, sets, checks |

## After the commit

| Page | What it covers |
| --- | --- |
| [Commit, hooks, observers and persistence](commit-and-persistence.md) | The commit sequence, after-commit hooks, observers, state initialization, identity, database boundaries |

## Observe and debug

| Page | What it covers |
| --- | --- |
| [Debug a call with logs](logs.md) | The runtime's `System.Logger` output at `DEBUG` and `TRACE` |
| [The call's flow](call-flow.md) | Typed values every step of a call shares, values applied only on commit, and the call's trail |
| [Inspect graphs and export diagrams](graph-inspection.md) | Reading a definition, Graphviz export from code and from the build, topology queries |
| [Diagnostics and troubleshooting](diagnostics.md) | Every `SG` diagnostic code and common build problems |
| [Runtime exceptions](runtime-exceptions.md) | Every exception the library throws, its phase, its accessors and what to investigate |

## Test your machines

| Page | What it covers |
| --- | --- |
| [Testing GraphMaquina machines](testing.md) | `graphmaquina-test`: entry points, identity checks, goldens, snapshots, what a check does not prove |
| [Testing samples: graphs, outcomes, probes and async](testing-samples.md) | Verified samples for graph, outcome, failure, recorder, probe, input and controlled async assertions |
| [Testing samples: recovery, sub-machines, automatic transitions and the call's flow](testing-advanced.md) | Verified samples for recovery rules, sub-machines and the flow and trail of a call, and the assertions on automatic transitions |

## Migrate an existing machine

| Page | What it covers |
| --- | --- |
| [Upgrading](upgrading.md) | Per release since 2.0.5: the workaround each feature replaces, and what no longer compiles |
| [Migrate a machine from another library](migrate-from-another-library.md) | The model, the procedure and every general state-machine concept: what GraphMaquina offers for it, where it is documented and what changes |
| [Migration patterns for concepts without an equivalent](migration-patterns.md) | Built and tested patterns for entry and exit actions, history states, parallel regions, timers and deferred events |

## Build tooling reference

| Page | What it covers |
| --- | --- |
| [Building with the typed graph API](typed-annotations-build.md) | The four build steps, where artifacts come from, the Gradle adapter |
| [The Maven adapter](build-maven.md) | The nine goals, the compiler execution they read, outputs, what the adapter requires and refuses |
| [Build troubleshooting and limits](build-troubleshooting.md) | Build failures, repeated builds and renames, generator limits, the causes of `SG602` |
| [Native images](native-image.md) | What GraalVM `native-image` built and ran without configuration, and with which versions |

## Find a feature

| I want to… | Read |
| --- | --- |
| Allow two different operations between the same pair of states | [Identity, not destination](graph-model.md#identity-not-destination) |
| Explain why a state refuses an operation | [Policies](graph-model.md#policies-every-node-answers) |
| Give a refusal data, such as a date or a limit, and read it by type | [Refuse with data](guard-evidence.md#refuse-with-data) |
| Show whether an operation is available, and why not | [Check an operation before you call it](eligibility.md) |
| Admit an edge only while another machine would admit an operation | [Check another machine from a guard](eligibility.md#check-another-machine-from-a-guard) |
| Run the first of several identifiers that is admitted | [Choose the first admitted transition](choices.md) |
| Ask whether something is allowed without moving the entity | [A gate](edge-kinds.md#a-gate-ask-a-permission-without-moving) |
| Reach a state that another system writes | [An external edge](edge-kinds.md#an-external-edge-a-move-another-system-makes) |
| Run or check an operation chosen by its identifier | [The facade's selector](graph-model.md#operations-and-internal-edges) |
| Read the time in a guard or an action, and fix it in a test | [Read the time of the call](guard-evidence.md#read-the-time-of-the-call) |
| Read a service once for several guards | [Read evidence once per request](guard-evidence.md#read-evidence-once-per-request) |
| Let the caller catch what a guard's service threw | [When reading the evidence fails](guard-evidence.md#when-reading-the-evidence-fails) |
| Pass a value from the caller to guards and actions | [Operations and internal edges](graph-model.md#operations-and-internal-edges) |
| Turn an expected failure into a state | [Domain failures](actions-and-failures.md#domain-failures) |
| Send different failures to different states | [Recovery rules](actions-and-failures.md#recover-by-failure-kind-and-exception-type) |
| Advance an entity on its own | [Automatic transitions](automatic-transitions.md) |
| Chain automatic edges only when you call advance | [Chain only on advance](automatic-transitions.md#chain-only-on-advance) |
| Map an outcome to an HTTP response | [Map an outcome to a response](outcomes.md#map-an-outcome-to-a-response) |
| Call a remote service from an action | [Asynchronous work](async.md) and [deadline rules](async-deadlines.md#deadline-rules) |
| Move several entities in one unit of work | [Cascade a transition](coordination.md#cascade-a-transition) |
| React when other machines change | [Watch other machines](coordination.md#watch-other-machines) |
| Run a whole machine inside one state | [Compose machines](composition.md) |
| Watch or bind a machine from another module | [Compose machines across modules and JARs](cross-module-composition.md) |
| See which machines a dependency exports | [See what a dependency exports](cross-module-composition.md#see-what-a-dependency-exports) |
| Build the machines once in Spring, CDI or by hand | [Dependency injection](dependency-injection.md) |
| Inspect a graph without its collaborators | [Inspect graphs and export diagrams](graph-inspection.md) |
| Keep a state the entity derives from other fields | [Derived state](commit-and-persistence.md#derived-state) |
| Run code only after a transition committed | [After-commit hooks](commit-and-persistence.md#after-commit-hooks) |
| Count or audit every call; an eligibility check is no call | [Observers](commit-and-persistence.md#observers) |
| Share values between the steps of one call | [The call's flow](call-flow.md) |
| See what a call did, step by step | [Logs](logs.md) and [the call's trail](call-flow.md#record-the-calls-trail) |
| Draw the graph | [Inspect graphs and export diagrams](graph-inspection.md) |
| Write every machine's diagram from Gradle or Maven | [Export from the command line](graph-inspection.md#export-from-the-command-line) |
| Draw a diagram in your own colors | [Change the colors](graph-inspection.md#change-the-colors) |
| Build a graph at runtime, without annotations | [Programmatic DSL](dsl.md) |
| Move a machine from another library to GraphMaquina | [Migrate a machine from another library](migrate-from-another-library.md) |
| Replace a workaround after an upgrade | [Upgrading](upgrading.md) |
| Compile a native executable | [Native images](native-image.md) |
| Pin a graph's structure in a test | [Goldens and structural snapshots](testing.md#goldens-and-structural-snapshots) |
| Decide in a test when an async callback answers | [Controlled asynchronous invocations](testing-samples.md#controlled-asynchronous-invocations) |
| Understand an `SG` error code | [Diagnostics](diagnostics.md) |

## Illustrations

| Page | What it covers |
| --- | --- |
| [Documentation illustrations](images/README.md) | The SVG illustrations the pages embed, and what each one shows |
