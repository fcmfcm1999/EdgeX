package com.fan.edgex.hook

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.ParcelFileDescriptor
import io.github.libxposed.api.XposedInterface
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method

class HookBridgeAndReflectTest {

    @After
    fun tearDown() {
        HookBridge.resetForTest()
    }

    // --- HookBridge.isCalledByUs tests ---

    @Test
    fun isCalledByUs_returnsFalseForExternalInputCallThroughHookBridge() {
        val stack = arrayOf(
            StackTraceElement("com.fan.edgex.hook.HookBridge", "isCalledByUs", "HookBridge.kt", 75),
            StackTraceElement("com.fan.edgex.hook.SystemServerHooks\$hook\$1", "before", "SystemServerHooks.kt", 142),
            StackTraceElement("com.fan.edgex.hook.LibXposedBackend", "hookMember\$lambda\$0", "LibXposedModule.kt", 52),
            StackTraceElement("io.github.libxposed.service.Bridge", "invoke", "Bridge.java", 100),
            StackTraceElement("com.android.server.input.InputManagerService", "filterInputEvent", "InputManagerService.java", 900),
        )
        assertFalse(HookBridge.isCalledByUs(stack))
    }

    @Test
    fun isCalledByUs_returnsTrueForReentrantInjectedEvent() {
        val stack = arrayOf(
            StackTraceElement("com.fan.edgex.hook.HookBridge", "isCalledByUs", "HookBridge.kt", 75),
            StackTraceElement("com.fan.edgex.hook.SystemServerHooks\$hook\$1", "before", "SystemServerHooks.kt", 142),
            StackTraceElement("com.fan.edgex.hook.LibXposedBackend", "hookMember\$lambda\$0", "LibXposedModule.kt", 52),
            StackTraceElement("io.github.libxposed.service.Bridge", "invoke", "Bridge.java", 100),
            StackTraceElement("com.android.server.input.InputManagerService", "filterInputEvent", "InputManagerService.java", 900),
            StackTraceElement("android.hardware.input.InputManager", "injectInputEvent", "InputManager.java", 1200),
            StackTraceElement("com.fan.edgex.hook.GestureActionDispatcher", "injectKey", "GestureActionDispatcher.kt", 300),
        )
        assertTrue(HookBridge.isCalledByUs(stack))
    }

    // --- LibXposedBackend tests ---

    @Test
    fun libXposedBackend_beforeEarlyReturnSkipsProceed() {
        val fakeXposed = FakeXposedInterface()
        HookBridge.installBackend(LibXposedBackend(fakeXposed))

        val method = SampleChild::class.java.getDeclaredMethod("compute", Boolean::class.javaPrimitiveType)
        HookBridge.hookMethod(method, object : MethodHookCallback {
            override fun before(ctx: HookContext) {
                ctx.result = 99
            }
        })

        val chain = FakeChain(method, SampleChild(), listOf(false))
        val out = fakeXposed.lastHooker!!.intercept(chain)

        assertEquals(99, out)
        assertFalse(chain.proceedCalled)
        assertFalse(chain.proceedWithArgsCalled)
    }

    @Test
    fun libXposedBackend_beforeArgMutationCallsProceedWithModifiedArgs() {
        val fakeXposed = FakeXposedInterface()
        HookBridge.installBackend(LibXposedBackend(fakeXposed))

        val method = SampleChild::class.java.getDeclaredMethod("compute", Boolean::class.javaPrimitiveType)
        HookBridge.hookMethod(method, object : MethodHookCallback {
            override fun before(ctx: HookContext) {
                ctx.args[0] = true
            }
        })

        val chain = FakeChain(method, SampleChild(), listOf(false), proceedReturn = 42)
        val out = fakeXposed.lastHooker!!.intercept(chain)

        assertEquals(42, out)
        assertFalse(chain.proceedCalled)
        assertTrue(chain.proceedWithArgsCalled)
        assertArrayEquals(arrayOf<Any?>(true), chain.proceededArgs)
    }

    @Test
    fun libXposedBackend_afterModifiesResult() {
        val fakeXposed = FakeXposedInterface()
        HookBridge.installBackend(LibXposedBackend(fakeXposed))

        val method = SampleChild::class.java.getDeclaredMethod("compute", Boolean::class.javaPrimitiveType)
        HookBridge.hookMethod(method, object : MethodHookCallback {
            override fun after(ctx: HookContext) {
                val base = ctx.result as Int
                ctx.result = base or 1
            }
        })

        val chain = FakeChain(method, SampleChild(), listOf(false), proceedReturn = 4)
        val out = fakeXposed.lastHooker!!.intercept(chain)

        assertEquals(5, out)
        assertTrue(chain.proceedCalled)
        assertFalse(chain.proceedWithArgsCalled)
    }

    // --- ReflectHelper tests ---

    @Test
    fun reflectHelper_readsAndWritesSuperclassFields() {
        val child = SampleChild()
        assertEquals("base", ReflectHelper.getObjectField(child, "secretName"))
        assertEquals(7, ReflectHelper.getIntField(child, "secretInt"))
        assertEquals(123L, ReflectHelper.getLongField(child, "secretLong"))
        assertTrue(ReflectHelper.getBooleanField(child, "secretFlag"))

        ReflectHelper.setIntField(child, "secretInt", 42)
        assertEquals(42, ReflectHelper.getIntField(child, "secretInt"))
    }

    @Test
    fun reflectHelper_callsInstanceAndStaticMethodsAndWrapsInvocationError() {
        val child = SampleChild()
        assertEquals(10, ReflectHelper.callMethod(child, "compute", true))
        assertEquals("hi:null", ReflectHelper.callMethod(child, "greet", "hi", null))
        assertEquals(84, ReflectHelper.callStaticMethod(SampleBase::class.java, "staticDouble", 42))

        val exact = ReflectHelper.findMethodExact(
            SampleChild::class.java,
            "greet",
            "java.lang.String",
            String::class.java,
        )
        assertNotNull(exact)
        assertNotNull(ReflectHelper.findClassIfExists(SampleChild::class.java.name, SampleChild::class.java.classLoader))
        assertNull(ReflectHelper.findClassIfExists("com.fan.edgex.NoSuchClassEver", SampleChild::class.java.classLoader))

        var missingThrown = false
        try {
            ReflectHelper.callMethod(child, "doesNotExist", true)
        } catch (_: NoSuchMethodError) {
            missingThrown = true
        }
        assertTrue(missingThrown)

        var invocationErrThrown = false
        try {
            ReflectHelper.callMethod(child, "alwaysThrows")
        } catch (e: ReflectHelper.InvocationTargetError) {
            invocationErrThrown = e.cause is IllegalArgumentException
        }
        assertTrue(invocationErrThrown)
    }

    // --- Fixtures ---

    private open class SampleBase {
        private val secretName: String = "base"
        private var secretInt: Int = 7
        private val secretLong: Long = 123L
        private val secretFlag: Boolean = true

        protected fun greet(prefix: String, suffix: String?): String = "$prefix:$suffix"

        companion object {
            @JvmStatic
            private fun staticDouble(x: Int): Int = x * 2
        }
    }

    private class SampleChild : SampleBase() {
        private fun compute(flag: Boolean): Int = if (flag) 10 else 0
        private fun alwaysThrows(): Unit = throw IllegalArgumentException("boom")
    }

    private class FakeChain(
        private val executable: Executable,
        private val thisObj: Any?,
        private val argList: List<Any?>,
        private val proceedReturn: Any? = null,
    ) : XposedInterface.Chain {
        var proceedCalled = false
        var proceedWithArgsCalled = false
        var proceededArgs: Array<Any?>? = null

        override fun getExecutable(): Executable = executable
        override fun getThisObject(): Any? = thisObj
        override fun getArgs(): List<Any?> = argList
        override fun getArg(index: Int): Any? = argList[index]

        override fun proceed(): Any? {
            proceedCalled = true
            return proceedReturn
        }

        override fun proceed(args: Array<Any?>): Any? {
            proceedWithArgsCalled = true
            proceededArgs = args
            return proceedReturn
        }

        override fun proceedWith(thisObject: Any): Any? = proceed()
        override fun proceedWith(thisObject: Any, args: Array<Any?>): Any? = proceed(args)
    }

    private class FakeXposedInterface : XposedInterface {
        var lastHooker: XposedInterface.Hooker? = null
        val logs = mutableListOf<String>()

        override fun getFrameworkName(): String = "FakeVector"
        override fun getFrameworkVersion(): String = "2.2"
        override fun getFrameworkVersionCode(): Long = 3080L
        override fun getFrameworkProperties(): Long = XposedInterface.PROP_CAP_SYSTEM

        override fun hook(origin: Executable): XposedInterface.HookBuilder =
            object : XposedInterface.HookBuilder {
                override fun setPriority(priority: Int) = this
                override fun setExceptionMode(mode: XposedInterface.ExceptionMode) = this
                override fun setId(id: String?) = this
                override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
                    lastHooker = hooker
                    return object : XposedInterface.HookHandle {
                        override fun getExecutable(): Executable = origin
                        override fun unhook() {}
                        override fun getId(): String? = null
                        override fun replaceHook(hooker: XposedInterface.Hooker) = this
                    }
                }
            }

        override fun hookClassInitializer(origin: Class<*>): XposedInterface.HookBuilder =
            throw UnsupportedOperationException()

        override fun deoptimize(executable: Executable): Boolean = false
        override fun getInvoker(method: Method): XposedInterface.Invoker<*, Method> =
            throw UnsupportedOperationException()
        override fun <T : Any?> getInvoker(constructor: Constructor<T>): XposedInterface.CtorInvoker<T> =
            throw UnsupportedOperationException()

        override fun log(priority: Int, tag: String?, msg: String) {
            logs.add("$tag: $msg")
        }

        override fun log(priority: Int, tag: String?, msg: String, tr: Throwable?) {
            logs.add("$tag: $msg (${tr?.message})")
        }

        override fun getModuleApplicationInfo(): ApplicationInfo = ApplicationInfo()
        override fun getRemotePreferences(group: String): SharedPreferences =
            throw UnsupportedOperationException()
        override fun listRemoteFiles(): Array<String> = emptyArray()
        override fun openRemoteFile(name: String): ParcelFileDescriptor =
            throw UnsupportedOperationException()
    }
}
