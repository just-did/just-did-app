package com.zhouyp.justdid.data.theme

import com.zhouyp.justdid.domain.theme.*
import org.junit.Assert.*
import org.junit.Test

class ThemeActivationStateTest {
    @Test fun pendingSelectionProtectsBothAndRejectsOldRevision(){
        val a=ThemeKey("example.a",1);val b=ThemeKey("example.b",1)
        val manifest=ThemeManifest(1,1,"DTCG-2025.10",a.id,"a","author",1,"1",8,1,emptySet(),"global.json","home.json",null,null,"test-1",emptyList())
        val active=ThemeSnapshot(a,manifest,"{}","{}",null,null,null)
        val state=ThemeRuntimeState(activeSnapshot=active,pendingKey=b,activationRevision=1)
        assertEquals(b,state.selectedKey);assertEquals(ThemeSelectionDecision.NO_CHANGE,state.selectionDecision(b))
        assertEquals(ThemeSelectionDecision.CANCEL_PENDING,state.selectionDecision(a))
        assertFalse(state.canRemove(a));assertFalse(state.canRemove(b));assertFalse(state.canRemove(ThemeKey.Builtin))
        assertTrue(state.canRemove(ThemeKey("example.other",1)))
        assertFalse(state.canCommitPending(b,1))
        val started=state.copy(pendingRenderStarted=true)
        assertTrue(started.canCommitPending(b,1))
        val aba=started.copy(activationRevision=3)
        assertFalse(aba.matchesPending(b,1));assertFalse(aba.canCommitPending(b,1))
        assertTrue(aba.canCommitPending(b,3))
        val cancelled=aba.copy(pendingKey=null,pendingRenderStarted=false,activationRevision=4)
        assertEquals(a,cancelled.selectedKey);assertFalse(cancelled.canCommitPending(b,3))
    }
}
