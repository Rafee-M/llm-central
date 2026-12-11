package org.llmcentral.app.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** The first-start intro's rules ({@link FirstStart}, owner 2026-11-06). */
public class FirstStartTest {

    private static String ids(List<Account> accounts) {
        StringBuilder sb = new StringBuilder();
        for (Account a : accounts) {
            sb.append(sb.length() == 0 ? "" : ",").append(a.id);
        }
        return sb.toString();
    }

    @Test
    public void onlyANewInstallSeesTheIntro() {
        assertTrue("new install", FirstStart.shouldShow(false, false, 1000L, 1000L));
        assertFalse("finished before", FirstStart.shouldShow(true, false, 1000L, 1000L));
        // A 1.0.0 user who never changed accounts has none saved: the update time tells them apart.
        assertFalse("updated from an older version", FirstStart.shouldShow(false, false, 1000L, 2000L));
        assertFalse("accounts saved already", FirstStart.shouldShow(false, true, 1000L, 1000L));
    }

    @Test
    public void disabledProvidersLoseTheirFirstAccountButDuckStays() {
        AccountStore store = AccountStore.fromJson(null);
        List<Account> removed = FirstStart.keepProviders(store, new HashSet<>(Arrays.asList("claude", "lumo")));
        assertEquals("duck,claude,lumo", ids(store.all()));
        assertEquals("chatgpt,deepseek,zai,gemini,venice,brave", ids(removed));
        // Even with nothing chosen, duck.ai stays (it can't be removed) and stays visible.
        AccountStore none = AccountStore.fromJson(null);
        FirstStart.keepProviders(none, new HashSet<>());
        assertEquals("duck", ids(none.visible()));
    }

    @Test
    public void choiceFromThePageIsChecked() {
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[\"claude\",\"gone\",\"lumo\"],"
                + "\"order\":[\"brave\",\"lumo\",\"venice\",\"gemini\",\"zai\",\"deepseek\",\"claude\",\"chatgpt\",\"duck\"]}");
        assertEquals(new HashSet<>(Arrays.asList("duck", "claude", "lumo")), c.enabled); // unknown dropped, duck always
        assertEquals("brave", c.order.get(0));
        FirstStart.Choice partial = FirstStart.parse("{\"enabled\":[\"claude\"],\"order\":[\"claude\"]}");
        assertNull("an incomplete order is ignored", partial.order);
        assertNull(FirstStart.parse("not json"));
        assertNull(FirstStart.parse(null));
    }

    // ---- 2026-12-11: duck.ai can be switched off, one "main AI", the drag sets the account menu order

    private static final String ORDER_CLAUDE_FIRST =
            "[\"claude\",\"lumo\",\"duck\",\"chatgpt\",\"deepseek\",\"zai\",\"gemini\",\"venice\",\"brave\"]";

    @Test
    public void duckCanBeSwitchedOff() {
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[\"lumo\",\"claude\"],\"order\":" + ORDER_CLAUDE_FIRST
                + ",\"main\":\"claude\",\"startOnMain\":true}");
        assertFalse("duck.ai off", c.enabled.contains("duck"));
        assertEquals("claude", c.main);
        assertTrue(c.startOnMain);
        AccountStore store = AccountStore.fromJson(null);
        Account main = FirstStart.apply(store, c);
        assertEquals("claude", main.id);
        assertEquals("claude,lumo", ids(store.visible())); // in the dragged order
        assertTrue("duck.ai is hidden, never removed", ids(store.all()).contains("duck"));
    }

    @Test
    public void allOffKeepsDuckVisible() {
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[],\"main\":\"claude\"}");
        assertEquals(new HashSet<>(Arrays.asList("duck")), c.enabled);
        assertEquals("duck", c.main);
        AccountStore store = AccountStore.fromJson(null);
        assertEquals("duck", FirstStart.apply(store, c).id);
        assertEquals("duck", ids(store.visible()));
    }

    @Test
    public void mainMustBeKept() {
        // a main that was switched off afterwards → the first kept provider in the dragged order
        String order = "[\"duck\",\"chatgpt\",\"claude\",\"deepseek\",\"zai\",\"gemini\",\"venice\",\"lumo\",\"brave\"]";
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[\"gemini\",\"claude\"],\"order\":"
                + "[\"brave\",\"claude\",\"gemini\",\"duck\",\"chatgpt\",\"deepseek\",\"zai\",\"venice\",\"lumo\"],"
                + "\"main\":\"chatgpt\"}");
        assertEquals("claude", c.main);
        // no order → the built-in order (Gemini comes after Claude)
        assertEquals("claude", FirstStart.parse("{\"enabled\":[\"gemini\",\"claude\"],\"main\":\"x\"}").main);
        // duck.ai kept and no main given → duck.ai
        assertEquals("duck", FirstStart.parse("{\"enabled\":[\"duck\",\"claude\"],\"order\":" + order
                + ",\"main\":\"\"}").main);
        assertFalse("startOnMain defaults to off (= where I left off)",
                FirstStart.parse("{\"enabled\":[\"claude\"],\"main\":\"claude\"}").startOnMain);
    }

    @Test
    public void oldAnswerStillWorks() {
        // The page before 2026-12-11 sent no "main": duck.ai was always on.
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[\"claude\"],\"order\":" + ORDER_CLAUDE_FIRST + "}");
        assertEquals(new HashSet<>(Arrays.asList("duck", "claude")), c.enabled);
        assertEquals("duck", c.main);
        assertFalse(c.startOnMain);
    }

    @Test
    public void accountMenuFollowsTheDrag() {
        FirstStart.Choice c = FirstStart.parse("{\"enabled\":[\"duck\",\"claude\",\"brave\"],\"order\":"
                + "[\"brave\",\"lumo\",\"venice\",\"gemini\",\"zai\",\"deepseek\",\"claude\",\"chatgpt\",\"duck\"],"
                + "\"main\":\"duck\"}");
        AccountStore store = AccountStore.fromJson(null);
        FirstStart.apply(store, c);
        assertEquals("brave,claude,duck", ids(store.visible()));
    }
}
