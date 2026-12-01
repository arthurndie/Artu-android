import com.hfatech.artu.core.AllSuites
import com.hfatech.artu.core.Runner
import kotlin.system.exitProcess

/**
 * Runs the core tests without JUnit (for computers that cannot download it). Not part of the Gradle build.
 * Usage: scripts/run-core-tests.sh
 */
fun main() {
    val (passed, failed, lines) = Runner.run(AllSuites.suites)
    println()
    println("Core tests: $passed passed, $failed failed")
    lines.forEach { println("  FAILED: $it") }
    exitProcess(if (failed == 0) 0 else 1)
}
