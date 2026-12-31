package com.suncli.groksocial.accessibility

import org.junit.Assert.*
import org.junit.Test

class LatestMessageGateTest {
    @Test fun newestIncomingAllowsReply() {
        assertTrue(LatestMessageGate.canReply("对方：你好\n我：早\n对方：吃了吗？"))
    }
    @Test fun ownOrAmbiguousLatestMessageBlocksReply() {
        assertFalse(LatestMessageGate.canReply("对方：过年回家吗\n我：不确定"))
        assertFalse(LatestMessageGate.canReply("对方：过年回家吗\n未知：嗯"))
        assertFalse(LatestMessageGate.canReply("[聊天应用包名] com.tencent.mm"))
    }
}
