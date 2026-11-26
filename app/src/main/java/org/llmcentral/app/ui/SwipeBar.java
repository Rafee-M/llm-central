package org.llmcentral.app.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

import org.llmcentral.app.R;

/**
 * The top bar's own layout (the root of {@code layout/top_bar.xml}): a plain horizontal LinearLayout that also
 * notices a <b>sideways slide</b> across it and asks for the next or previous account (Settings → Behaviour →
 * "Swipe to switch accounts", {@link BarSwipe}; PROJECT.md R-SW-4).
 *
 * <p><b>How a container sees a slide that starts on a button:</b> Android first offers every touch to the container's
 * {@link #onInterceptTouchEvent}. This class watches quietly (returns false), so taps on the chip, 🔍 and ⚙ work as
 * before. Only once the finger has moved sideways further than Android's "touch slop" (the distance a tap may wobble)
 * and clearly more sideways than up or down, it returns true: from then on the slide is the bar's
 * ({@link #onTouchEvent}), and the button under the finger gets a "cancel" instead of a click.
 * Docs: https://developer.android.com/develop/ui/views/touch-and-input/gestures/viewgroup</p>
 *
 * <p>While sliding, the account chip follows the finger a little and springs back when it is lifted, so the gesture
 * can be seen; at the first or last account it just springs back. A switch gives a light tick (haptic).</p>
 */
public class SwipeBar extends LinearLayout {

    /** The screen behind the bar (MainActivity). */
    public interface Listener {
        /** Read when a touch starts: the Settings switch. */
        boolean swipeEnabled();

        /** @param step +1 = next account, -1 = previous. @return true if another account is now on screen */
        boolean onSwipe(int step);
    }

    /** The chip follows the finger at this fraction of the slide, at most {@link #MAX_FOLLOW_DP}. */
    private static final float FOLLOW = 0.4f;
    private static final int MAX_FOLLOW_DP = 48;

    private final int touchSlop;
    private final int minFlingVelocity;
    private final int maxFlingVelocity;
    private final float minDistance;
    private final float maxFollow;

    private Listener listener;
    private VelocityTracker velocity;
    private boolean tracking;   // this touch may become a slide (the switch is on)
    private boolean sliding;    // it is one: the bar owns the touch
    private float downX;
    private float downY;

    public SwipeBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        ViewConfiguration config = ViewConfiguration.get(context);
        touchSlop = config.getScaledTouchSlop();
        minFlingVelocity = config.getScaledMinimumFlingVelocity();
        maxFlingVelocity = config.getScaledMaximumFlingVelocity();
        float density = context.getResources().getDisplayMetrics().density;
        minDistance = BarSwipe.MIN_DISTANCE_DP * density;
        maxFollow = MAX_FOLLOW_DP * density;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return handle(event);
    }

    /**
     * Touches the bar itself receives: the slide after {@link #onInterceptTouchEvent} took it, or a touch on the
     * bar's empty part (no button under the finger). A plain tap there does nothing; {@link #performClick} is called
     * for it as Android's accessibility rules expect from a view that reads touches.
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        boolean wasSliding = sliding;
        boolean used = handle(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP && !wasSliding) {
            performClick();
        }
        return used || event.getActionMasked() == MotionEvent.ACTION_DOWN && tracking;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** @return true while the touch is a slide (the bar owns it) */
    private boolean handle(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Both methods see the first touch when it lands on the empty part: start over each time.
                tracking = listener != null && listener.swipeEnabled();
                sliding = false;
                if (!tracking) {
                    return false;
                }
                downX = event.getX();
                downY = event.getY();
                if (velocity == null) {
                    velocity = VelocityTracker.obtain();
                } else {
                    velocity.clear();
                }
                velocity.addMovement(event);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) {
                    return false;
                }
                velocity.addMovement(event);
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!sliding && Math.abs(dx) > touchSlop && Math.abs(dx) > 2 * Math.abs(dy)) {
                    sliding = true;
                    // The screen behind (e.g. a scroll container) must not take the slide away now.
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }
                if (sliding) {
                    follow(Math.max(-maxFollow, Math.min(maxFollow, dx * FOLLOW)));
                }
                return sliding;
            case MotionEvent.ACTION_UP:
                if (!sliding) {
                    reset();
                    return false;
                }
                velocity.addMovement(event);
                velocity.computeCurrentVelocity(1000, maxFlingVelocity); // pixels per second
                int step = BarSwipe.step(event.getX() - downX, velocity.getXVelocity(), minDistance,
                        minFlingVelocity);
                if (step != 0 && listener.onSwipe(step)) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                reset();
                return true;
            case MotionEvent.ACTION_CANCEL:
                boolean was = sliding;
                reset();
                return was;
            default:
                return sliding;
        }
    }

    /** Moves the account chip with the finger (visual feedback only). */
    private void follow(float x) {
        View chip = findViewById(R.id.providerChip);
        if (chip != null) {
            chip.setTranslationX(x);
        }
    }

    private void reset() {
        View chip = findViewById(R.id.providerChip);
        if (chip != null && chip.getTranslationX() != 0) {
            chip.animate().translationX(0).setDuration(150).start();
        }
        tracking = false;
        sliding = false;
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        reset();
        super.onDetachedFromWindow();
    }
}
