package org.llmcentral.app.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.llmcentral.app.R;
import org.llmcentral.app.theme.Scheme;

/**
 * The menu a long-press on a link opens (roadmap card E, competitor.md I-2): the link's address, then
 * "Open in browser", "Copy link" and "Share link". MainActivity decides when it opens (only http(s) links, see
 * web/LinkCleaner) and passes the address already cleaned of tracking parameters; this class only draws it.
 *
 * <p><b>Looks:</b> the same Material 3 card as the account menu ({@link SwitcherPopup}: its rows, icons, text sizes,
 * divider, corner radius and shadow are reused, not copied), so the app's two native menus match.</p>
 *
 * <p><b>Where:</b> at the finger, moved left/up when it would leave the screen ({@link #place}). A
 * {@link PopupWindow} is a small floating window; "focusable" means Back or a tap outside closes it.
 * Docs: https://developer.android.com/reference/android/widget/PopupWindow</p>
 */
public final class LinkMenu {

    /** What the menu's rows do (MainActivity). Each gets the cleaned address. */
    public interface Host {
        void openInBrowser(String url);

        void copy(String url);

        void share(String url);
    }

    private LinkMenu() {
    }

    /**
     * Shows the menu.
     *
     * @param anchor the tab (WebView) that was long-pressed
     * @param x      where the finger was, in pixels inside {@code anchor}
     * @param y      same, from the top of {@code anchor}
     * @param url    the address to show and use (already cleaned)
     * @return the open menu, so the screen can close it (tab switch, screen closed)
     */
    public static PopupWindow show(View anchor, float x, float y, String url, Scheme scheme, Host host) {
        Context context = anchor.getContext();
        int pad = ProviderBadge.dp(context, 8);
        View root = anchor.getRootView();
        int margin = ProviderBadge.dp(context, 16);
        int width = Math.min(ProviderBadge.dp(context, 280), root.getWidth() - 2 * margin);

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad, pad, pad);
        GradientDrawable background = new GradientDrawable(); // the account menu's card
        background.setColor(scheme.get(Scheme.SURFACE_CONTAINER));
        background.setCornerRadius(ProviderBadge.dp(context, 20));
        list.setBackground(background);

        // The address, up to two lines: what will be opened, copied or shared (already without trackers).
        TextView address = SwitcherPopup.text(context, url, 13, scheme.get(Scheme.ON_SURFACE_VARIANT));
        address.setSingleLine(false);
        address.setMaxLines(2);
        address.setEllipsize(TextUtils.TruncateAt.END);
        address.setPadding(ProviderBadge.dp(context, 12), pad, ProviderBadge.dp(context, 16), pad);
        list.addView(address);
        list.addView(SwitcherPopup.divider(context, scheme, pad));

        PopupWindow popup = new PopupWindow(list, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setElevation(ProviderBadge.dp(context, 6));
        popup.setOutsideTouchable(true);
        list.addView(row(context, scheme, R.drawable.ic_open_in_new, R.string.link_open_in_browser, popup,
                () -> host.openInBrowser(url)));
        list.addView(row(context, scheme, R.drawable.ic_content_copy, R.string.link_copy, popup,
                () -> host.copy(url)));
        list.addView(row(context, scheme, R.drawable.ic_share, R.string.link_share, popup,
                () -> host.share(url)));

        // Measure first, so the menu can be kept fully on screen.
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int[] at = new int[2];
        anchor.getLocationInWindow(at);
        int left = place(at[0] + Math.round(x), width, root.getWidth(), margin);
        int top = place(at[1] + Math.round(y), list.getMeasuredHeight(), root.getHeight(), margin);
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, left, top);
        return popup;
    }

    /**
     * Where the menu starts along one axis: at the finger if it fits before the edge, else ending at the finger
     * (opening left / upwards), and never closer than {@code margin} to either edge.
     *
     * @param finger the finger's position (px, window coordinates)
     * @param size   the menu's width or height
     * @param limit  the window's width or height
     */
    static int place(int finger, int size, int limit, int margin) {
        int start = finger + size <= limit - margin ? finger : finger - size;
        return Math.max(margin, Math.min(start, limit - margin - size));
    }

    /** One row: icon + text, like the account menu's "Active accounts" row; tapping closes the menu first. */
    private static View row(Context context, Scheme scheme, int iconRes, int textRes, PopupWindow popup,
                            Runnable action) {
        LinearLayout row = SwitcherPopup.baseRow(context, v -> {
            popup.dismiss();
            action.run();
        });
        ImageView icon = SwitcherPopup.rowIcon(context, scheme, iconRes);
        row.addView(icon, new LinearLayout.LayoutParams(ProviderBadge.dp(context, 32), ProviderBadge.dp(context, 32)));
        TextView label = SwitcherPopup.text(context, context.getString(textRes), 16, scheme.get(Scheme.ON_SURFACE));
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.setMarginStart(ProviderBadge.dp(context, 14));
        row.addView(label, params);
        return row;
    }
}
