package it.skrape.script.host

import kotlin.test.Test

/** The scripted WPT tree-construction rows from the pinned parser corpus. */
class ScriptedTreeTest {
    @Test
    fun adoptionPreservesOriginalAttributes() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_adoption01.dat:1",
                "<p><b id=\"A\"><script>document.getElementById(\"A\").id = \"B\"</script></p>TEXT</b>",
                "| <html>\n|   <head>\n|   <body>\n|     <p>\n|       <b>\n|         id=\"B\"\n|         <script>\n|           \"document.getElementById(\"A\").id = \"B\"\"\n|     <b>\n|       id=\"A\"\n|       \"TEXT\"",
            )
        }
    }

    @Test
    fun formattingListSurvivesFontMutation() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_ark.dat:1",
                "<p><font size=4><font size=4><font size=4><script>document.getElementsByTagName(\"font\")[2].setAttribute(\"size\", \"5\");</script><font size=4><p>X",
                "| <html>\n|   <head>\n|   <body>\n|     <p>\n|       <font>\n|         size=\"4\"\n|         <font>\n|           size=\"4\"\n|           <font>\n|             size=\"5\"\n|             <script>\n|               \"document.getElementsByTagName(\"font\")[2].setAttribute(\"size\", \"5\");\"\n|             <font>\n|               size=\"4\"\n|     <p>\n|       <font>\n|         size=\"4\"\n|         <font>\n|           size=\"4\"\n|           <font>\n|             size=\"4\"\n|             \"X\"",
            )
        }
    }

    @Test
    fun fosterElementAfterMovingTable() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_foster01.dat:1",
                "<table><tr><script>var t=document.querySelector('table');document.documentElement.remove();document.appendChild(t)</script><b>",
                "| <table>\n|   <tbody>\n|     <tr>\n|       <script>\n|         \"var t=document.querySelector('table');document.documentElement.remove();document.appendChild(t)\"",
            )
        }
    }

    @Test
    fun fosterTextAfterMovingTable() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_foster01.dat:2",
                "<table><tr><script>var t=document.querySelector('table');document.documentElement.remove();document.appendChild(t)</script>FOSTERTEXT",
                "| <table>\n|   <tbody>\n|     <tr>\n|       <script>\n|         \"var t=document.querySelector('table');document.documentElement.remove();document.appendChild(t)\"",
            )
        }
    }

    @Test
    fun insertsWrittenTextBeforeRemainingInput() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_webkit01.dat:1",
                "1<script>document.write(\"2\")</script>3",
                "| <html>\n|   <head>\n|   <body>\n|     \"1\"\n|     <script>\n|       \"document.write(\"2\")\"\n|     \"23\"",
            )
        }
    }

    @Test
    fun handlesNestedScriptWrites() {
        for (engine in listOf(NgEngine, AppleEngine)) {
            checkTree(
                engine,
                "scripted_webkit01.dat:2",
                "1<script>document.write(\"<script>document.write('2')</scr\"+ \"ipt><script>document.write('3')</scr\" + \"ipt>\")</script>4",
                "| <html>\n|   <head>\n|   <body>\n|     \"1\"\n|     <script>\n|       \"document.write(\"<script>document.write('2')</scr\"+ \"ipt><script>document.write('3')</scr\" + \"ipt>\")\"\n|     <script>\n|       \"document.write('2')\"\n|     \"2\"\n|     <script>\n|       \"document.write('3')\"\n|     \"34\"",
            )
        }
    }
}
