package org.llmcentral.app.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** LinkMenu.place: the long-press menu stays on screen (plain arithmetic; the rest of LinkMenu needs a phone). */
public class LinkMenuTest {

    @Test
    public void opensAtTheFingerWhenItFits() {
        assertEquals(100, LinkMenu.place(100, 300, 1080, 40));
    }

    @Test
    public void opensTowardsTheFingerNearTheFarEdge() {
        assertEquals(700, LinkMenu.place(1000, 300, 1080, 40));   // ends at the finger
    }

    @Test
    public void neverLeavesTheWindow() {
        assertEquals(40, LinkMenu.place(1000, 1000, 1080, 40));   // fits neither way: kept by the near edge
        assertEquals(40, LinkMenu.place(100, 2000, 1080, 40));    // taller than the window: starts at the margin
        assertEquals(740, LinkMenu.place(1079, 300, 1080, 40));   // the finger at the very edge
    }
}
