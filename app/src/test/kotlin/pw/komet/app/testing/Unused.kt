package pw.komet.app.testing

import java.lang.reflect.Proxy

/** A source a test never reaches: any call fails the test at once, naming the method. */
inline fun <reified T : Any> unused(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
    when (method.name) {
        "toString" -> "unused ${T::class.java.simpleName}"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> throw AssertionError("${T::class.java.simpleName}.${method.name} was not expected")
    }
} as T
