package org.llmcentral.app.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.llmcentral.app.provider.Providers;

public class LinkCleanerTest {

    @Test
    public void removesTrackingParametersAndKeepsTheRest() {
        // ChatGPT adds utm_source=chatgpt.com to the sources it cites.
        assertEquals("https://example.com/a?id=7&page=2",
                LinkCleaner.clean("https://example.com/a?utm_source=chatgpt.com&id=7&fbclid=XYZ&page=2"));
        assertEquals("https://example.com/a?id=7",
                LinkCleaner.clean("https://example.com/a?id=7&UTM_Medium=x&GCLID=1&msclkid=2"));  // any letter case
    }

    @Test
    public void dropsTheQuestionMarkWhenNothingIsLeftAndKeepsTheFragment() {
        assertEquals("https://example.com/a", LinkCleaner.clean("https://example.com/a?utm_source=x&utm_medium=y"));
        assertEquals("https://example.com/a#part-2", LinkCleaner.clean("https://example.com/a?utm_campaign=z#part-2"));
        // A fragment is never cleaned: single-page sites may keep their own state there.
        assertEquals("https://example.com/#/p?utm_source=x", LinkCleaner.clean("https://example.com/#/p?utm_source=x"));
    }

    @Test
    public void leavesAnAddressWithoutTrackingExactlyAsItWas() {
        String odd = "https://example.com/s?q=a%20b&&x=&utmost=1&notutm_source=2&v=utm_source";
        assertSame(odd, LinkCleaner.clean(odd)); // no parameter removed → the same string, not a rebuilt one
        String plain = "https://example.com/path";
        assertSame(plain, LinkCleaner.clean(plain));
        assertNull(LinkCleaner.clean(null));
    }

    @Test
    public void onlyWebLinksGetTheMenu() {
        assertTrue(LinkCleaner.isMenuLink("https://example.com/"));
        assertTrue(LinkCleaner.isMenuLink("HTTP://example.com/"));
        assertFalse(LinkCleaner.isMenuLink("javascript:void(0)"));
        assertFalse(LinkCleaner.isMenuLink("blob:https://claude.ai/123"));
        assertFalse(LinkCleaner.isMenuLink("data:text/plain,hi"));
        assertFalse(LinkCleaner.isMenuLink("mailto:a@b.c"));
        assertFalse(LinkCleaner.isMenuLink("https://"));
        assertFalse(LinkCleaner.isMenuLink(null));
    }

    @Test
    public void onlyLinksThatLeaveTheSiteGetTheMenu() {
        // A source ChatGPT cites: a tap sends it to the browser, so the app's menu is offered.
        assertTrue(LinkCleaner.offersMenu("https://example.com/a?utm_source=chatgpt.com", "example.com", Providers.CHATGPT));
        // The site's own links (its chat list, its pages) and shared sign-in pages load in the tab: the long-press stays
        // the site's (it may have its own menu there).
        assertFalse(LinkCleaner.offersMenu("https://chatgpt.com/c/123", "chatgpt.com", Providers.CHATGPT));
        assertFalse(LinkCleaner.offersMenu("https://auth.openai.com/x", "auth.openai.com", Providers.CHATGPT));
        assertFalse(LinkCleaner.offersMenu("https://accounts.google.com/", "accounts.google.com", Providers.CLAUDE));
        assertFalse(LinkCleaner.offersMenu("https://duckduckgo.com/?q=x", "duckduckgo.com", Providers.DUCK));
        // Not a web link, or no host: never.
        assertFalse(LinkCleaner.offersMenu("mailto:a@b.c", null, Providers.CHATGPT));
        assertFalse(LinkCleaner.offersMenu("https://example.com/", null, Providers.CHATGPT));
    }
}
