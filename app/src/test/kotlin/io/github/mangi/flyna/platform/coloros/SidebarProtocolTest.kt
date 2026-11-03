package io.github.mangi.flyna.platform.coloros

import io.github.mangi.flyna.config.PinnedTarget
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarProtocolTest {
    @Test
    fun legacyDirectoryWithoutShortcutMetadataRemainsValid() {
        val clone = PinnedTarget.Sidebar(PinnedTarget.Kind.CloneApp, "clone", 0)
        assertTrue(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", false, false, null, -1))
        val tool = PinnedTarget.Sidebar(PinnedTarget.Kind.Tool, "tool", 0)
        assertTrue(SidebarEntryProtocol.isShortcutMetadataValid(tool, "", false, false, null, -1))
    }

    @Test
    fun suppliedShortcutMetadataMustIdentifyADifferentValidCloneUser() {
        val clone = PinnedTarget.Sidebar(PinnedTarget.Kind.CloneApp, "clone", 0)
        assertTrue(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", true, true, "com.example.Main", 999))
        assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", true, false, "com.example.Main", -1))
        assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", false, true, null, 999))
        for (user in listOf(-1, 0, 21_475)) {
            assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", true, true, "com.example.Main", user))
        }
        assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(clone, "", true, true, "com.example.Main", 999))
        assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(clone, "com.example", true, true, "", 999))
        val tool = PinnedTarget.Sidebar(PinnedTarget.Kind.Tool, "tool", 0)
        assertFalse(SidebarEntryProtocol.isShortcutMetadataValid(tool, "com.example", true, true, "com.example.Main", 999))
    }

    @Test
    fun onlyTheExpectedUidAndProtocolVersionAreTrusted() {
        assertTrue(SidebarProtocol.isTrustedPeer(1000, 1000, 1))
        assertFalse(SidebarProtocol.isTrustedPeer(10226, 1000, 1))
        assertFalse(SidebarProtocol.isTrustedPeer(0, 1000, 1))
        assertFalse(SidebarProtocol.isTrustedPeer(1000, 1000, 2))
        assertFalse(SidebarProtocol.isTrustedPeer(-1, -1, 1))
    }

    @Test
    fun deadlinesMustBeFutureAndBounded() {
        assertTrue(SidebarProtocol.isValidDeadline(2100, 100, 2000))
        assertFalse(SidebarProtocol.isValidDeadline(100, 100, 2000))
        assertFalse(SidebarProtocol.isValidDeadline(2101, 100, 2000))
        assertFalse(SidebarProtocol.isValidDeadline(Long.MAX_VALUE, 100, 2000))
        assertFalse(SidebarProtocol.isValidDeadline(Long.MIN_VALUE, 100, 2000))
    }

    @Test
    fun requestIdsMustBeCanonicalBoundedUuids() {
        assertTrue(SidebarProtocol.isValidRequestId("017500b2-fc2a-4403-aa28-196cfc137a68"))
        assertFalse(SidebarProtocol.isValidRequestId("1-1-1-1-1"))
        assertFalse(SidebarProtocol.isValidRequestId("x".repeat(36)))
        assertFalse(SidebarProtocol.isValidRequestId("x".repeat(10000)))
    }
}
