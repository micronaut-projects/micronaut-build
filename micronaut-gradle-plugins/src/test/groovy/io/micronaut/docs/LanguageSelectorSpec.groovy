package io.micronaut.docs

import org.htmlunit.StringWebResponse
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlPage
import org.htmlunit.html.DomElement
import spock.lang.Specification

/**
 * Runs the script of the guides that selects the language and the build tool of the samples.
 */
class LanguageSelectorSpec extends Specification {

    private static final URL ADDRESS = new URL("https://docs.example/guide.html")
    private static final List<String> SAMPLES = ["java", "python", "typescript"]
    private static final List<String> BUILDS = ["gradle", "maven", "pyronaut"]

    private final WebClient client = new WebClient()

    def cleanup() {
        client.close()
    }

    def "TypeScript goes with npm on a page that shows npm"() {
        given:
        def page = open(BUILDS + "npm")

        expect:
        visible(page) == ["java", "gradle"]

        and: 'a language selects its build tool, and a build tool its language'
        select(page, "typescript") == ["typescript", "npm"]
        select(page, "maven") == ["java", "maven"]
        select(page, "npm") == ["typescript", "npm"]
        select(page, "python") == ["python", "pyronaut"]
        select(page, "java") == ["java", "gradle"]
    }

    def "TypeScript leaves the build tool as it is on a page without npm"() {
        given:
        def page = open(BUILDS)

        expect:
        select(page, "maven") == ["java", "maven"]
        select(page, "typescript") == ["typescript", "maven"]
        select(page, "gradle") == ["typescript", "gradle"]
        select(page, "python") == ["python", "pyronaut"]
        select(page, "typescript") == ["typescript", "gradle"]
    }

    def "what was selected on one page is corrected on another that shows other build tools"() {
        when:
        select(open(BUILDS + "npm"), "typescript")
        def without = open(BUILDS)

        then:
        visible(without) == ["typescript", "gradle"]
        stored(without) == ["typescript", "gradle"]

        when:
        select(without, "maven")
        def with = open(BUILDS + "npm")

        then:
        visible(with) == ["typescript", "npm"]
        stored(with) == ["typescript", "npm"]
    }

    def "text marked for some languages is shown to the readers of those"() {
        given:
        def page = open(BUILDS, """
            <div id="all">For all</div>
            <div id="typescript" class="paragraph lang-typescript">For TypeScript</div>
            <div id="jvm" class="openblock lang-java lang-kotlin lang-groovy">For the JVM</div>
            <div id="scripts" class="paragraph lang-python lang-typescript">For the others</div>
            <div id="groovy" class="paragraph lang-groovy">For a language the page has no sample of</div>
        """)

        expect:
        shown(page) == ["all", "jvm", "groovy"]

        when:
        select(page, "typescript")

        then:
        shown(page) == ["all", "typescript", "scripts", "groovy"]

        when:
        select(page, "python")

        then:
        shown(page) == ["all", "scripts", "groovy"]

        when:
        select(page, "java")

        then:
        shown(page) == ["all", "jvm", "groovy"]
    }

    def "text goes with the samples where the page has none of the language chosen elsewhere"() {
        given:
        def text = """
            <div id="typescript" class="paragraph lang-typescript">For TypeScript</div>
            <div id="scala" class="paragraph lang-scala">For Scala</div>
            <div id="jvm" class="openblock lang-java lang-kotlin lang-groovy">For the JVM</div>
        """

        when:
        select(open(BUILDS, text), "typescript")
        def page = open(BUILDS, text, ["java", "scala"])

        then:
        visible(page).first() == "java"
        shown(page) == ["typescript", "jvm"]

        when:
        select(page, "scala")

        then:
        shown(page) == ["typescript", "scala"]
    }

    def "text that has the only sample to select its language with is not hidden"() {
        given:
        def text = """<div id="typescript" class="openblock lang-typescript">${["java", "typescript"].collect { sample(it) }.join()}</div>
            <div id="jvm" class="openblock lang-java">For Java</div>"""

        when: "no other sample of the page has a language"
        def page = open(BUILDS, text, [])

        then:
        shown(page) == ["typescript", "jvm"]

        when:
        select(page, "typescript")
        select(page, "java")

        then:
        shown(page) == ["typescript", "jvm"]

        when: "another sample has it"
        page = open(BUILDS, text, ["java", "typescript"])

        then:
        shown(page) == ["jvm"]
    }

    private static List<String> shown(HtmlPage page) {
        page.querySelectorAll("#text > div")
            .findAll { !((DomElement) it).getAttribute("class").split(" ").contains("hidden") }
            .collect { ((DomElement) it).id }
    }

    private HtmlPage open(List<String> builds, String text = "", List<String> samples = SAMPLES) {
        def html = """<!DOCTYPE html><html><head><title>Guide</title><style>.hidden { display: none; }</style></head><body>
            <div id="text">${text}</div>
            <div>${samples.collect { sample(it) }.join()}</div>
            <div>${builds.collect { sample(it) }.join()}</div>
            <script>var hljs = { highlightBlock: function () {} };</script>
            <script>${script()}</script></body></html>"""
        client.loadWebResponseInto(new StringWebResponse(html, ADDRESS), client.currentWindow) as HtmlPage
    }

    private static String sample(String id) {
        """<div class="listingblock multi-language-sample"><div class="content"><pre><code class="language-$id hljs" data-lang="$id">$id</code></pre></div></div>"""
    }

    private static String script() {
        new File("src/main/template/js/multi-language-sample.js").text
    }

    // Selects a language or a build tool, and returns what the page then shows, which is what it keeps too
    private static List<String> select(HtmlPage page, String id) {
        page.querySelector(".language-option[data-lang='$id']").click()
        assert stored(page) == visible(page)
        visible(page)
    }

    private static List<String> visible(HtmlPage page) {
        page.querySelectorAll(".multi-language-sample")
            .findAll { !((DomElement) it).getAttribute("class").split(" ").contains("hidden") }
            .collect { ((DomElement) it).getAttribute("data-lang") }
    }

    private static List<String> stored(HtmlPage page) {
        ["language", "build"].collect {
            page.executeJavaScript("window.localStorage.getItem('preferred-micronaut-$it')").javaScriptResult as String
        }
    }
}
