package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The languages of the fenced blocks the tests cut out of the guides, by the first word of their info string. */
@Getter
@RequiredArgsConstructor
enum Language {

    JAVA("java"),
    KOTLIN("kotlin");

    private final String infoWord;
}
