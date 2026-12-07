package com.fan.edgex.hook

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Member

/**
 * Legacy Xposed API 82 backend used only when loaded via assets/xposed_init.
 */
internal object LegacyXposedBackend : HookBackend {
    override val name: String = "xposed-api-82"

    override fun log(message: String) {
        XposedBridge.log(message)
    }

    override fun hookMember(member: Member, callback: MethodHookCallback): Boolean {
        XposedBridge.hookMethod(member, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val args = param.args ?: emptyArray()
                val ctx = HookContext(member, param.thisObject, args)
                callback.before(ctx)
                if (ctx.returnEarly) {
                    param.result = ctx.result
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val args = param.args ?: emptyArray()
                val ctx = HookContext(member, param.thisObject, args)
                ctx.enterAfterPhase(param.result)
                callback.after(ctx)
                if (ctx.resultModifiedInAfter) {
                    param.result = ctx.result
                }
            }
        })
        return true
    }
}
