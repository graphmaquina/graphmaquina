package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * The report that a build writes of a JUnit test class, whose root element is {@code suite}. The elements and the
 * attributes the tests of the guide read are spelled here alone.
 */
record JUnitReport(Element suite) {

    static JUnitReport read(Path file) throws IOException, ParserConfigurationException, SAXException {
        return new JUnitReport(XmlFile.root(file));
    }

    /** The name of {@code element}, a suite or a test case. */
    static String name(Element element) {
        return element.getAttribute("name");
    }

    /** The name of the class that declares {@code testCase}. */
    static String className(Element testCase) {
        return testCase.getAttribute("classname");
    }

    /** How many tests ran, as the report writes it. */
    String tests() {
        return suite.getAttribute("tests");
    }

    List<Element> testCases() {
        return elements("testcase");
    }

    /** Fails if a test failed, ended in an error or was skipped; the message says so of {@code place}. */
    void assertAllPassed(String place) {
        for (String attribute : List.of("failures", "errors", "skipped")) {
            assertEquals("0", suite.getAttribute(attribute), "unexpected " + attribute + " in " + place);
        }
    }

    /** The messages of the failed and erroneous tests, each on its own line. */
    String failureMessages() {
        StringBuilder messages = new StringBuilder();
        for (String tag : List.of("failure", "error")) {
            for (Element failed : elements(tag)) {
                messages.append("\n").append(name((Element) failed.getParentNode())).append(": ")
                        .append(failed.getAttribute("message"));
            }
        }
        return messages.toString();
    }

    private List<Element> elements(String tag) {
        NodeList nodes = suite.getElementsByTagName(tag);
        List<Element> elements = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            elements.add((Element) nodes.item(index));
        }
        return elements;
    }
}
