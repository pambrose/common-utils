package smoke

// Every module on one classpath, as in an application that uses them all. ModuleSmoke.kt runs each on its own.
fun main() {
  println("common: ${commonSmoke()}")
}
