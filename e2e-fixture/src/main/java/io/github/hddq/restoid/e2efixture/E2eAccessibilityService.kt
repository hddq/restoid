package io.github.hddq.restoid.e2efixture

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class E2eAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
