package consumer;

import java.nio.file.Path;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The directories, and the links to one, that the golden tests make in their temporary directory. */
@Getter
@RequiredArgsConstructor
enum Folder {

    ROOT("root"),
    OUTSIDE("outside"),
    INSIDE("inside"),
    MODULE("module"),
    SHARED("shared"),
    ALIAS("alias"),
    AWAY("away"),
    GOLDEN("golden"),
    CONTRACTS("contracts");

    private final String path;

    Path in(Path parent) {
        return parent.resolve(path);
    }
}
