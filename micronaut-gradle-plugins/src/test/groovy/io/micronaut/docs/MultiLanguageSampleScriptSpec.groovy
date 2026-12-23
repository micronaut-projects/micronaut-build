package io.micronaut.docs

import org.htmlunit.MockWebConnection
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlPage
import spock.lang.AutoCleanup
import spock.lang.Specification

class MultiLanguageSampleScriptSpec extends Specification {

    private static final String SCRIPT = new File("src/main/template/js/multi-language-sample.js").text

    @AutoCleanup
    WebClient browser = new WebClient()

    void "every language of the snippet macro can be selected in the guide"() {
        given:
        def constants = SCRIPT.findAll(/var (LANG_\w+) = "(\w+)";/) { all, name, value -> [name, value] }.collectEntries()
        def supported = (SCRIPT =~ /var MICRONAUT_SUPPORTED_LANGS = \[(.*)];/)[0][1].split(",").collect { constants[it.trim()] }

        expect:
        supported as Set == SnippetSourceResolver.languages as Set
    }

    void "the text of a language is shown while the language is selected"() {
        when: "the guide is opened for the first time"
        def page = guide(snippet("java"), snippet("scala"), text("java"), text("scala"), text("java", "scala"), text("python"))

        then:
        visibleText(page) == ["java", "java scala", "python"]

        when:
        page.querySelector(".language-option[data-lang=scala]").click()

        then:
        visibleText(page) == ["scala", "java scala", "python"]

        when:
        page.querySelector(".language-option[data-lang=java]").click()

        then:
        visibleText(page) == ["java", "java scala", "python"]
    }

    void "the text of a language stays visible on a page without a tab for the language"() {
        expect:
        visibleText(guide(snippet("scala"), text("scala"))) == ["scala"]
    }

    private HtmlPage guide(String... blocks) {
        // Loaded as a page of a site: the script starts with the DOMContentLoaded event
        def connection = new MockWebConnection()
        connection.setDefaultResponse("<html><head><script>$SCRIPT</script></head><body>${blocks.join('')}</body></html>")
        browser.webConnection = connection
        browser.getPage("https://guide.example/")
    }

    private static String snippet(String language) {
        "<div class='multi-language-sample'><pre><code data-lang='$language'>$language code</code></pre></div>"
    }

    private static String text(String... languages) {
        "<div class='openblock ${languages.collect { "lang-$it" }.join(' ')}'>${languages.join(' ')}</div>"
    }

    private static List<String> visibleText(HtmlPage page) {
        page.querySelectorAll(".openblock").findAll { !it.getAttribute("class").split(" ").contains("hidden") }*.textContent
    }
}
