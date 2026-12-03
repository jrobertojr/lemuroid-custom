package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import android.content.SharedPreferences
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.view.Choreographer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.swordfish.lemuroid.lib.preferences.PerformanceProfile
import com.swordfish.lemuroid.lib.preferences.PerformanceProfileManager
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import java.util.concurrent.atomic.AtomicLong

@Composable
fun rememberFrontend3DProfile(): PerformanceProfile {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { SharedPreferencesHelper.getSharedPreferences(context) }
    var profile by remember(context) { mutableStateOf(PerformanceProfileManager.getActiveProfile(context)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == PerformanceProfileManager.PREF_KEY_PERFORMANCE_PROFILE) {
                profile = PerformanceProfileManager.getActiveProfile(context)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return profile
}

/** Captures this surface so disposing an earlier effect cannot pause its replacement. */
@Composable
fun Bind3DSurfaceLifecycle(view: GLSurfaceView?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view?.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            view?.onPause()
        }
    }
}

/** Requests frames only while resumed; rendering remains owned by the GLSurfaceView's GL thread. */
@Composable
fun Bind3DFrameClock(
    view: GLSurfaceView?,
    invalidationKey: Any? = Unit,
    animateInPerformance: Boolean = false,
    profile: PerformanceProfile? = null,
    shouldRenderFrame: (() -> Boolean)? = null,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resolvedProfile = profile ?: rememberFrontend3DProfile()
    val currentShouldRenderFrame by rememberUpdatedState(shouldRenderFrame)
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val activeUntil = remember { AtomicLong(SystemClock.uptimeMillis() + 900L) }
    var wakeClock by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(view, resolvedProfile, resumed, animateInPerformance) {
        val surface = view
        if (surface == null || !resumed) {
            wakeClock = null
            onDispose { }
        } else {
            surface.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            val choreographer = Choreographer.getInstance()
            activeUntil.set(SystemClock.uptimeMillis() + 900L)
            var lastFrameNanos = 0L
            var scheduled = false
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    val keepRunning = currentShouldRenderFrame?.invoke() ?: true
                    if (!keepRunning) {
                        scheduled = false
                        return
                    }
                    val fps = when (resolvedProfile) {
                        PerformanceProfile.QUALITY, PerformanceProfile.MAX_QUALITY -> 60
                        PerformanceProfile.BALANCED -> 30
                        PerformanceProfile.PERFORMANCE ->
                            if (animateInPerformance) 20 else if (SystemClock.uptimeMillis() < activeUntil.get()) 30 else 4
                        PerformanceProfile.MAX_PERFORMANCE ->
                            if (animateInPerformance) 15 else if (SystemClock.uptimeMillis() < activeUntil.get()) 20 else 4
                    }
                    // Native vsync does not invalidate Compose or redraw the Android view tree.
                    if (fps == 60 || frameTimeNanos - lastFrameNanos >= 1_000_000_000L / fps - 1_000_000L) {
                        surface.requestRender()
                        lastFrameNanos = frameTimeNanos
                    }
                    choreographer.postFrameCallback(this)
                }
            }
            val wake: () -> Unit = {
                activeUntil.set(SystemClock.uptimeMillis() + 900L)
                surface.requestRender()
                if (!scheduled) {
                    scheduled = true
                    lastFrameNanos = 0L
                    choreographer.postFrameCallback(callback)
                }
            }
            wakeClock = wake
            surface.requestRender()
            scheduled = true
            choreographer.postFrameCallback(callback)
            onDispose {
                if (wakeClock === wake) {
                    wakeClock = null
                }
                scheduled = false
                choreographer.removeFrameCallback(callback)
            }
        }
    }

    LaunchedEffect(invalidationKey) {
        activeUntil.set(SystemClock.uptimeMillis() + 900L)
        wakeClock?.invoke()
    }
}
