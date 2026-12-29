package smoke

// Runs commonMain's code with every module on one classpath. ModuleSmoke.kt runs each module on its own.
fun main() {
  println("common: ${commonSmoke()}")
}
