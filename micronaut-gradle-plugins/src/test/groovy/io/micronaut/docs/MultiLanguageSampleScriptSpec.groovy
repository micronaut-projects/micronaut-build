package io.micronaut.docs

import spock.lang.Specification

class MultiLanguageSampleScriptSpec extends Specification {

    void "every language of the snippet macro can be selected in the guide"() {
        given:
        String script = new File("src/main/template/js/multi-language-sample.js").text
        def constants = script.findAll(/var (LANG_\w+) = "(\w+)";/) { all, name, value -> [name, value] }.collectEntries()
        def supported = (script =~ /var MICRONAUT_SUPPORTED_LANGS = \[(.*)];/)[0][1].split(",").collect { constants[it.trim()] }

        expect:
        supported as Set == SnippetSourceResolver.languages as Set
    }

    void "text with the role of a language is shown and hidden with the language"() {
        given:
        String script = new File("src/main/template/js/multi-language-sample.js").text

        expect:
        script.contains('MICRONAUT_SUPPORTED_LANGS.map(function (lang) { return ".lang-" + lang; })')
        script.contains('document.querySelectorAll(languageTextSelector)')
    }
}
