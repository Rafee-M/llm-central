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
}
