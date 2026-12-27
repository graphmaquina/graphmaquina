package io.github.graphmaquina.maven;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The compiler arguments of one execution of the compiler, in the order it passes them to javac, and what javac makes
 * of the options among them. The options this plugin does not know are kept and never looked at.
 */
final class JavacArguments {

    private final List<JavacArgument> arguments;

    JavacArguments(List<JavacArgument> arguments) {
        this.arguments = List.copyOf(arguments);
    }

    /**
     * The value javac takes for {@code option} from these arguments, that of its last occurrence under any of its
     * names: the argument that follows it, or, for a name spelled with two dashes, what follows an {@code =} in the
     * same argument. An occurrence that no argument follows gives an empty value.
     *
     * @return how the build spells that last occurrence, and its value; empty when no argument gives the option
     */
    Optional<Setting> last(JavacOption option) {
        Optional<Setting> last = Optional.empty();
        for (int index = 0; index < arguments.size(); index++) {
            JavacArgument argument = arguments.get(index);
            if (option.isSpelledBy(argument)) {
                // The value is the next argument, which is then no option of its own.
                String value = index + 1 < arguments.size() ? arguments.get(++index).value() : "";
                last = Optional.of(setting(argument + " " + value, new SettingValue(value)));
                continue;
            }
            Optional<SettingValue> joined = option.valueIn(argument);
            if (joined.isPresent()) {
                last = Optional.of(setting(argument.value(), joined.get()));
            }
        }
        return last;
    }

    /**
     * The argument after the last one that is {@code option}, wherever that one stands, the value of another option
     * included; empty when none is, or when it is the last argument of all.
     */
    Optional<JavacArgument> afterLast(JavacOption option) {
        for (int index = arguments.size() - 1; index >= 0; index--) {
            if (option.isSpelledBy(arguments.get(index))) {
                return arguments.stream().skip(index + 1L).findFirst();
            }
        }
        return Optional.empty();
    }

    /** Every argument that gives {@code option}, in order: how the build spells it, and the value it gives. */
    List<Setting> all(JoinedJavacOption option) {
        List<Setting> all = new ArrayList<>();
        for (JavacArgument argument : arguments) {
            option.valueIn(argument).ifPresent((SettingValue value) -> all.add(setting(argument.value(), value)));
        }
        return all;
    }

    /** One of these arguments as a setting, which a refusal quotes as {@code argumentText}. */
    private static Setting setting(String argumentText, SettingValue value) {
        return new Setting(describe(argumentText), value);
    }

    /** Names, in a message, the compiler argument {@code spelled}. */
    static String describe(Object spelled) {
        return "the compiler argument " + spelled;
    }
}
