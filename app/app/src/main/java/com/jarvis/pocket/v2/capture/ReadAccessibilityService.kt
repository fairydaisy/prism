package com.jarvis.pocket.v2.capture

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class ReadAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
