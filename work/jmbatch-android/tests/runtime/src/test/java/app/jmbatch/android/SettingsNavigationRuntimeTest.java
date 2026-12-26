package app.jmbatch.android;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={29,35}, qualifiers="w390dp-h844dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class SettingsNavigationRuntimeTest {
    private ActivityController<Activity> controller;
    private ViewGroup page;
    private ScrollView scroll;
    private final TextView[] links = new TextView[4];

    @Before public void setUp() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity a = controller.get();
        SettingsScreen settings = new SettingsScreen(a, Store.get(a), new GithubUpdates(a, new Button(a)),
                () -> {}, () -> new TextView(a), () -> {});
        page = (ViewGroup) settings.build(() -> {}, () -> {});
        ViewGroup nav = (ViewGroup) page.getChildAt(0);
        int count = 0;
        for (int i = 0; i < nav.getChildCount(); i++) {
            View child = nav.getChildAt(i);
            if (child instanceof TextView && !(child instanceof Button) && child.isClickable())
                links[count++] = (TextView) child;
        }
        assertEquals(4, count);
        scroll = (ScrollView) page.getChildAt(1);
        layout(844);
        selected(0);
    }

    @After public void finish() {
        controller.pause().stop().destroy();
    }

    private void layout(int height) {
        page.measure(View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, 390, height);
    }

    private void selected(int index) {
        for (int i = 0; i < links.length; i++) {
            assertEquals(i == index, links[i].isSelected());
            assertEquals(i == index ? Ui.EMPHASIS : Ui.INK, links[i].getCurrentTextColor());
        }
    }

    private void settle(int index) {
        selected(index);
        for (int frame = 0; frame < 24; frame++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            scroll.computeScroll();
            selected(index);
        }
    }

    @Test public void clickAndManualScrollUseTheSamePositions() {
        int height = scroll.getChildAt(0).getHeight();
        layout(height - 63);
        int[] positions = new int[links.length];
        for (int i = 1; i < links.length; i++) {
            assertTrue(links[i].performClick());
            settle(i);
            positions[i] = scroll.getScrollY();
            assertTrue(positions[i] > positions[i - 1]);
        }
        assertEquals(63, positions[3]);
        for (int i = 2; i >= 0; i--) {
            scroll.scrollTo(0, positions[i]);
            selected(i);
        }
        links[3].performClick();
        links[1].performClick();
        settle(1);
        assertEquals(positions[1], scroll.getScrollY());
    }

    @Test public void fullyVisiblePageStillSelectsTheClickedLink() {
        layout(scroll.getChildAt(0).getHeight() + 100);
        for (int i : new int[]{2, 1, 1, 3, 0}) {
            links[i].performClick();
            settle(i);
            assertEquals(0, scroll.getScrollY());
        }
    }
}
