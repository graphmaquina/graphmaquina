package consumer;

import io.github.graphmaquina.test.internal.GoldenResource;
import java.nio.file.Path;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The goldens the tests read and write, each with the name its resource has. The last four are checked in. A name the
 * library must refuse is not one of them: the test that gives it writes it out.
 */
@Getter
@RequiredArgsConstructor
enum Golden {

    X("x.dot"),
    Y("y.dot"),
    ABSENT("absent.dot"),
    INSIDE("inside.dot"),
    GOLDEN_X("golden/x.dot"),
    GOLDEN_Y("golden/y.dot"),
    GOLDEN_ABSENT("golden/absent.dot"),
    NEVER_WRITTEN("golden/never-written.dot"),
    DEEP_X("deep/nested/x.dot"),
    MODULE_X("module/x.dot"),
    MODULE_Y("module/y.dot"),
    ALIAS_X("alias/nested/x.dot"),
    AWAY_X("away/x.dot"),
    AWAY_NESTED_X("away/nested/x.dot"),
    AWAY_MISSING_X("away/missing/nested/x.dot"),
    AUTOMATIC_SNAPSHOT("contracts/automatic.graph"),
    SIMPLE("golden/simple.dot"),
    TYPED_RECOVERY("golden/typed-recovery.dot"),
    SUBMACHINE("golden/submachine.dot"),
    SIMPLE_SNAPSHOT("contracts/simple.graph");

    /** What some editors save before a text, and no part of it. */
    static final String BYTE_ORDER_MARK = "\uFEFF";

    /** What a golden holds before an update of it, or a test that must leave it as it is. */
    static final String OLD = "old\n";

    private final String path;

    GoldenResource resource() {
        return new GoldenResource(path);
    }

    /** The file of its name under {@code directory}, which is the golden itself when that is the source root. */
    Path in(Path directory) {
        return directory.resolve(path);
    }
}
