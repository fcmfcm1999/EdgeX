package com.fan.edgex.hook

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Pure Java reflection helper replacing de.robv.android.xposed.XposedHelpers so
 * hook code has zero runtime dependency on legacy Xposed API 82.
 */
object ReflectHelper {

    class InvocationTargetError(cause: Throwable?) : Error(cause)

    fun findClass(className: String, classLoader: ClassLoader?): Class<*> {
        val loader = classLoader ?: ClassLoader.getSystemClassLoader()
        return try {
            Class.forName(className, false, loader)
        } catch (e: ClassNotFoundException) {
            throw NoClassDefFoundError(e.message).apply { initCause(e) }
        }
    }

    fun findClassIfExists(className: String, classLoader: ClassLoader?): Class<*>? {
        return try {
            findClass(className, classLoader)
        } catch (_: Throwable) {
            null
        }
    }

    fun findField(clazz: Class<*>, fieldName: String): Field {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(fieldName).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        throw NoSuchFieldError("${clazz.name}#$fieldName")
    }

    fun getObjectField(obj: Any, fieldName: String): Any? {
        return findField(obj.javaClass, fieldName).get(obj)
    }

    fun getBooleanField(obj: Any, fieldName: String): Boolean {
        return findField(obj.javaClass, fieldName).getBoolean(obj)
    }

    fun getIntField(obj: Any, fieldName: String): Int {
        return findField(obj.javaClass, fieldName).getInt(obj)
    }

    fun getLongField(obj: Any, fieldName: String): Long {
        return findField(obj.javaClass, fieldName).getLong(obj)
    }

    fun setIntField(obj: Any, fieldName: String, value: Int) {
        findField(obj.javaClass, fieldName).setInt(obj, value)
    }

    fun findMethodExact(clazz: Class<*>, methodName: String, vararg parameterTypes: Any): Method {
        val resolvedTypes = resolveParameterTypes(clazz.classLoader, parameterTypes)
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredMethod(methodName, *resolvedTypes).apply {
                    isAccessible = true
                }
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        throw NoSuchMethodError(
            "${clazz.name}#$methodName(${resolvedTypes.joinToString(",") { it.name }})"
        )
    }

    fun findConstructorExact(clazz: Class<*>, vararg parameterTypes: Any): Constructor<*> {
        val resolvedTypes = resolveParameterTypes(clazz.classLoader, parameterTypes)
        return try {
            clazz.getDeclaredConstructor(*resolvedTypes).apply { isAccessible = true }
        } catch (_: NoSuchMethodException) {
            throw NoSuchMethodError(
                "${clazz.name}#<init>(${resolvedTypes.joinToString(",") { it.name }})"
            )
        }
    }

    fun callMethod(obj: Any, methodName: String, vararg args: Any?): Any? {
        val method = findMethodBestMatch(obj.javaClass, methodName, args, staticOnly = false)
        return invokeMethod(method, obj, args)
    }

    fun callStaticMethod(clazz: Class<*>, methodName: String, vararg args: Any?): Any? {
        val method = findMethodBestMatch(clazz, methodName, args, staticOnly = true)
        return invokeMethod(method, null, args)
    }

    private fun invokeMethod(method: Method, receiver: Any?, args: Array<out Any?>): Any? {
        return try {
            method.invoke(receiver, *args)
        } catch (e: InvocationTargetException) {
            throw InvocationTargetError(e.cause)
        }
    }

    private fun resolveParameterTypes(
        classLoader: ClassLoader?,
        parameterTypes: Array<out Any>,
    ): Array<Class<*>> {
        return Array(parameterTypes.size) { index ->
            when (val item = parameterTypes[index]) {
                is Class<*> -> item
                is String -> findClass(item, classLoader)
                else -> throw IllegalArgumentException("Parameter type must be Class or String: $item")
            }
        }
    }

    private fun findMethodBestMatch(
        clazz: Class<*>,
        methodName: String,
        args: Array<out Any?>,
        staticOnly: Boolean,
    ): Method {
        var bestMatch: Method? = null
        var bestScore = Int.MAX_VALUE

        val visited = HashSet<Class<*>>()
        val queue = ArrayDeque<Class<*>>()
        queue.add(clazz)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue

            for (method in current.declaredMethods) {
                if (method.name != methodName) continue
                if (staticOnly && !Modifier.isStatic(method.modifiers)) continue
                val paramTypes = method.parameterTypes
                if (paramTypes.size != args.size) continue

                val score = matchScore(paramTypes, args)
                if (score < bestScore) {
                    bestScore = score
                    bestMatch = method
                    if (score == 0) {
                        return method.apply { isAccessible = true }
                    }
                }
            }

            current.superclass?.let { queue.add(it) }
            if (!staticOnly) {
                for (iface in current.interfaces) {
                    queue.add(iface)
                }
            }
        }

        return bestMatch?.apply { isAccessible = true }
            ?: throw NoSuchMethodError(
                "${clazz.name}#$methodName(${args.joinToString(",") { it?.javaClass?.name ?: "null" }})"
            )
    }

    private fun matchScore(paramTypes: Array<Class<*>>, args: Array<out Any?>): Int {
        var score = 0
        for (i in paramTypes.indices) {
            val expected = paramTypes[i]
            val arg = args[i]
            if (arg == null) {
                if (expected.isPrimitive) return Int.MAX_VALUE
                score += 1
                continue
            }
            val actual = arg.javaClass
            if (expected == actual) continue
            if (expected.isPrimitive) {
                val boxed = primitiveToWrapper(expected)
                if (boxed == actual) {
                    score += 1
                    continue
                }
                if (isPrimitiveWidening(wrapperToPrimitive(actual), expected)) {
                    score += 2
                    continue
                }
                return Int.MAX_VALUE
            }
            if (expected.isAssignableFrom(actual)) {
                score += 2
                continue
            }
            return Int.MAX_VALUE
        }
        return score
    }

    private fun primitiveToWrapper(primitive: Class<*>): Class<*> = when (primitive) {
        Boolean::class.javaPrimitiveType -> java.lang.Boolean::class.java
        Byte::class.javaPrimitiveType -> java.lang.Byte::class.java
        Short::class.javaPrimitiveType -> java.lang.Short::class.java
        Char::class.javaPrimitiveType -> java.lang.Character::class.java
        Int::class.javaPrimitiveType -> java.lang.Integer::class.java
        Long::class.javaPrimitiveType -> java.lang.Long::class.java
        Float::class.javaPrimitiveType -> java.lang.Float::class.java
        Double::class.javaPrimitiveType -> java.lang.Double::class.java
        else -> primitive
    }

    private fun wrapperToPrimitive(wrapper: Class<*>): Class<*>? = when (wrapper) {
        java.lang.Boolean::class.java -> Boolean::class.javaPrimitiveType
        java.lang.Byte::class.java -> Byte::class.javaPrimitiveType
        java.lang.Short::class.java -> Short::class.javaPrimitiveType
        java.lang.Character::class.java -> Char::class.javaPrimitiveType
        java.lang.Integer::class.java -> Int::class.javaPrimitiveType
        java.lang.Long::class.java -> Long::class.javaPrimitiveType
        java.lang.Float::class.java -> Float::class.javaPrimitiveType
        java.lang.Double::class.java -> Double::class.javaPrimitiveType
        else -> null
    }

    private fun isPrimitiveWidening(from: Class<*>?, to: Class<*>): Boolean {
        if (from == null) return false
        return when (from) {
            Byte::class.javaPrimitiveType ->
                to == Short::class.javaPrimitiveType ||
                    to == Int::class.javaPrimitiveType ||
                    to == Long::class.javaPrimitiveType ||
                    to == Float::class.javaPrimitiveType ||
                    to == Double::class.javaPrimitiveType
            Short::class.javaPrimitiveType, Char::class.javaPrimitiveType ->
                to == Int::class.javaPrimitiveType ||
                    to == Long::class.javaPrimitiveType ||
                    to == Float::class.javaPrimitiveType ||
                    to == Double::class.javaPrimitiveType
            Int::class.javaPrimitiveType ->
                to == Long::class.javaPrimitiveType ||
                    to == Float::class.javaPrimitiveType ||
                    to == Double::class.javaPrimitiveType
            Long::class.javaPrimitiveType ->
                to == Float::class.javaPrimitiveType ||
                    to == Double::class.javaPrimitiveType
            Float::class.javaPrimitiveType -> to == Double::class.javaPrimitiveType
            else -> false
        }
    }
}
