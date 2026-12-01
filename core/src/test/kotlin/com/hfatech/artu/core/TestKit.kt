package com.hfatech.artu.core

import java.io.File
import java.nio.file.Files as NioFiles

/**
 * A tiny test kit with no dependencies. The same test functions run under JUnit (CoreTest.kt, in Gradle) and under the
 * stand-alone runner (core/src/localRunner, used where Maven Central is not reachable).
 */
class TestFailure(message: String) : AssertionError(message)

object Check {
    fun that(condition: Boolean, what: String) {
        if (!condition) throw TestFailure(what)
    }

    fun <T> eq(actual: T, expected: T, what: String) {
        if (actual != expected) throw TestFailure("$what — expected <$expected> but was <$actual>")
    }

    fun contains(text: String?, part: String, what: String) {
        if (text == null || part !in text) throw TestFailure("$what — <$part> not found in <${text?.take(300)}>")
    }

    inline fun <reified E : Throwable> throws(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return
            throw TestFailure("$what — threw ${e.javaClass.simpleName} instead of ${E::class.java.simpleName}: ${e.message}")
        }
        throw TestFailure("$what — nothing was thrown")
    }
}

object Tmp {
    fun dir(prefix: String = "artu-test"): File = NioFiles.createTempDirectory(prefix).toFile().also { it.deleteOnExit() }
}

/** A fake internet: answers by URL, records what was sent. */
class FakeTransport(val handler: (method: String, url: String, headers: Map<String, String>, body: String?) -> HttpResponse) : Transport {
    val sent = ArrayList<Triple<String, Map<String, String>, String?>>()
    var streamLines: List<String>? = null

    override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, timeoutMs: Int): HttpResponse {
        val b = body?.toString(Charsets.UTF_8)
        sent.add(Triple(url, headers, b))
        return handler(method, url, headers, b)
    }

    override fun stream(url: String, headers: Map<String, String>, body: ByteArray, onLine: (String) -> Boolean, timeoutMs: Int): Int {
        sent.add(Triple(url, headers, body.toString(Charsets.UTF_8)))
        val lines = streamLines ?: handler("POST", url, headers, body.toString(Charsets.UTF_8)).body.lines()
        for (l in lines) if (!onLine(l)) break
        return 200
    }
}

/** A pretend brain that answers from a script: each call returns the next StepOut. */
class ScriptBrain(
    override val name: String,
    private val script: MutableList<(List<Msg>) -> StepOut>,
    private val usage: Usage? = null,
    private val fail: Throwable? = null,
) : Brain {
    override val cfg = Brains.find(name) ?: Brains.ALL.first()
    override val model = "test-model"
    override val vision = false
    override val streams = false
    val seen = ArrayList<List<Msg>>()
    val systems = ArrayList<String>()
    override fun available() = true
    override fun listModels() = listOf("test-model")
    override fun step(system: String, msgs: List<Msg>, specs: List<ToolSpec>, onText: ((String?) -> Unit)?, acc: Usage.Acc?, modelOverride: String?): StepOut {
        fail?.let { throw it }
        seen.add(msgs.toList())
        systems.add(system)
        usage?.add(acc, name, 100, 20, 50)
        if (script.isEmpty()) return StepOut("Done. RESULT: SUCCESS", emptyList())
        return script.removeAt(0)(msgs)
    }
}

class Suite(val name: String, val cases: List<Pair<String, () -> Unit>>)

/** Runs every case of every suite; returns (passed, failed, failure lines). */
object Runner {
    fun run(suites: List<Suite>, print: (String) -> Unit = ::println): Triple<Int, Int, List<String>> {
        var passed = 0
        val failures = ArrayList<String>()
        for (s in suites) {
            print("== ${s.name}")
            for ((case, fn) in s.cases) {
                try {
                    fn()
                    passed++
                    print("  ok   $case")
                } catch (e: Throwable) {
                    val line = "${s.name} › $case: ${e.javaClass.simpleName}: ${e.message}"
                    failures.add(line)
                    print("  FAIL $case\n       ${e.javaClass.simpleName}: ${e.message}")
                    if (e !is TestFailure) e.stackTrace.take(6).forEach { print("         at $it") }
                }
            }
        }
        return Triple(passed, failures.size, failures)
    }
}
