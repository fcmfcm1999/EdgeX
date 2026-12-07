package com.fan.edgex.hook

import android.view.MotionEvent

object ScrollHook {
    private const val TAG = "EdgeX.ScrollHook"

    fun install() {
        try {
            // Hook ScrollView.onGenericMotionEvent
            val scrollViewClass = ReflectHelper.findClass("android.widget.ScrollView", null)
            HookBridge.findAndHookMethod(
                scrollViewClass,
                "onGenericMotionEvent",
                MotionEvent::class.java,
                callback = object : MethodHookCallback {
                    override fun before(ctx: HookContext) {
                        val event = ctx.args[0] as MotionEvent
                        val axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                        if (axisValue == 100000.0f || axisValue == -100000.0f) {
                            val scrollView = ctx.thisObject ?: return
                            if (axisValue == 100000.0f) {
                                ReflectHelper.callMethod(scrollView, "smoothScrollTo", 0, 0)
                            } else {
                                val range = ReflectHelper.callMethod(scrollView, "computeVerticalScrollRange") as Int
                                ReflectHelper.callMethod(scrollView, "smoothScrollTo", 0, range)
                            }
                            ctx.result = true
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            HookBridge.log("$TAG: ScrollView hook failed: ${t.message}")
        }

        try {
            // Hook AbsListView.onGenericMotionEvent
            val absListViewClass = ReflectHelper.findClass("android.widget.AbsListView", null)
            val gridViewClass = ReflectHelper.findClass("android.widget.GridView", null)
            HookBridge.findAndHookMethod(
                absListViewClass,
                "onGenericMotionEvent",
                MotionEvent::class.java,
                callback = object : MethodHookCallback {
                    override fun before(ctx: HookContext) {
                        val event = ctx.args[0] as MotionEvent
                        val axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                        if (axisValue == 100000.0f || axisValue == -100000.0f) {
                            val absListView = ctx.thisObject ?: return
                            if (axisValue != 100000.0f) {
                                val count = ReflectHelper.callMethod(absListView, "getCount") as Int
                                ReflectHelper.callMethod(absListView, "smoothScrollToPosition", count - 1)
                            } else if (gridViewClass.isInstance(absListView)) {
                                ReflectHelper.callMethod(absListView, "smoothScrollToPositionFromTop", 0, 0)
                            } else {
                                ReflectHelper.callMethod(absListView, "smoothScrollToPosition", 0)
                            }
                            ctx.result = true
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            HookBridge.log("$TAG: AbsListView hook failed: ${t.message}")
        }

        try {
            // Hook WebView.onGenericMotionEvent
            val webViewClass = ReflectHelper.findClass("android.webkit.WebView", null)
            HookBridge.findAndHookMethod(
                webViewClass,
                "onGenericMotionEvent",
                MotionEvent::class.java,
                callback = object : MethodHookCallback {
                    private fun computeWebViewScroll(delta: Int): Int {
                        if (delta != 0) {
                            return (delta * 200) / Math.sqrt(delta.toDouble()).toInt()
                        }
                        return 0
                    }

                    override fun before(ctx: HookContext) {
                        val event = ctx.args[0] as MotionEvent
                        val axisValue = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                        if (axisValue == 100000.0f || axisValue == -100000.0f) {
                            val webView = ctx.thisObject ?: return
                            val offset = ReflectHelper.callMethod(webView, "computeVerticalScrollOffset") as Int
                            val range = if (axisValue == 100000.0f) {
                                -computeWebViewScroll(offset)
                            } else {
                                val totalRange = ReflectHelper.callMethod(webView, "computeVerticalScrollRange") as Int
                                computeWebViewScroll(totalRange - offset)
                            }
                            if (range != 0) {
                                ReflectHelper.callMethod(webView, "flingScroll", 0, range)
                            }
                            ctx.result = true
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            HookBridge.log("$TAG: WebView hook failed: ${t.message}")
        }
    }
}
