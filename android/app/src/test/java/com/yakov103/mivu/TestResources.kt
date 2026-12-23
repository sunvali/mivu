package com.yakov103.mivu

import android.content.res.Resources
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** The app's English string resources for JVM tests, read from the XML it ships; android.jar's own [Resources] is a stub. */
class TestResources private constructor() : Resources(null, null, null) {
    override fun getText(id: Int): CharSequence = getString(id)
    override fun getString(id: Int): String = strings.getValue(names.getValue(id))
    override fun getString(id: Int, vararg formatArgs: Any?): String = getString(id).format(*formatArgs)
    override fun getStringArray(id: Int): Array<String> = arrays.getValue(names.getValue(id)).toTypedArray()
    override fun getQuantityString(id: Int, quantity: Int): String =
        plurals.getValue(names.getValue(id)).let { if (quantity == 1) it.getValue("one") else it.getValue("other") }
    override fun getQuantityString(id: Int, quantity: Int, vararg formatArgs: Any?): String = getQuantityString(id, quantity).format(*formatArgs)

    companion object {
        /** Built without the stub's constructor, which throws. */
        val english: Resources by lazy {
            val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
            unsafe.allocateInstance(TestResources::class.java) as Resources
        }

        private val names: Map<Int, String> by lazy {
            listOf(R.string::class.java, R.plurals::class.java, R.array::class.java).flatMap { it.fields.toList() }.associate { it.getInt(null) to it.name }
        }
        private val roots by lazy {
            File("src/main/res/values").listFiles { f -> f.name.startsWith("strings") }!!.map { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement }
        }
        private val strings by lazy { elements("string").associate { it.getAttribute("name") to text(it) } }
        private val plurals by lazy { elements("plurals").associate { p -> p.getAttribute("name") to items(p).associate { it.getAttribute("quantity") to text(it) } } }
        private val arrays by lazy { elements("string-array").associate { a -> a.getAttribute("name") to items(a).map(::text) } }

        private fun elements(tag: String) = roots.flatMap { children(it, tag) }
        private fun items(parent: Element) = children(parent, "item")
        private fun children(parent: Element, tag: String) = parent.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
        /** aapt's own reading: outer quotes keep spaces, and a backslash escapes the next character. */
        private fun text(element: Element): String = element.textContent.trim()
            .let { if (it.length > 1 && it.startsWith('"') && it.endsWith('"')) it.drop(1).dropLast(1) else it.replace(Regex("\\s+"), " ") }
            .replace(Regex("""\\(u[0-9a-fA-F]{4}|.)""")) { m ->
                m.groupValues[1].let { if (it.length == 5) it.drop(1).toInt(16).toChar().toString() else if (it == "n") "\n" else it }
            }
    }
}
