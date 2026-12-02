package org.llmcentral.app.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;
import org.llmcentral.app.account.Account;

public class SiteDataCleanerTest {

    private static List<String> ids(List<Account> accounts) {
        List<String> out = new ArrayList<>();
        for (Account a : accounts) {
            out.add(a.id);
        }
        return out;
    }

    @Test
    public void onlyAccountsWithTheirOwnExistingContainerAndNeverDuckAi() {
        Account duck = new Account("duck", "duck", "duck.ai", true);
        Account claude = new Account("claude", "claude", "Claude", true);
        Account work = new Account("chatgpt_2", "chatgpt", "Work", false);   // hidden accounts are cleaned too
        Account fresh = new Account("deepseek", "deepseek", "DeepSeek", true); // never opened: no container yet
        List<Account> all = Arrays.asList(duck, claude, work, fresh);
        // duck.ai's chats live in its site data (no login to keep): it is never a target, whatever the store says.
        HashSet<String> existing = new HashSet<>(Arrays.asList("Default", claude.profileName(), work.profileName(),
                duck.profileName() == null ? "Default" : duck.profileName()));
        assertEquals(Arrays.asList("claude", "chatgpt_2"), ids(SiteDataCleaner.targets(all, existing)));
    }

    @Test
    public void nothingToDoWithoutContainers() {
        Account claude = new Account("claude", "claude", "Claude", true);
        assertTrue(SiteDataCleaner.targets(Collections.singletonList(claude), Collections.emptySet()).isEmpty());
        assertTrue(SiteDataCleaner.targets(Collections.emptyList(), new HashSet<>(Arrays.asList("acct_claude"))).isEmpty());
    }
}
