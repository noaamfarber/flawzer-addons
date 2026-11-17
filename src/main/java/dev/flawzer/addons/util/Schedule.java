package dev.flawzer.addons.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * kittycat's Schedule, client side (CC0). Each START_CLIENT_TICK every task's count is read and then lowered by one;
 * a task whose count was 0 or less is taken off and its callback handed to {@code Minecraft.execute}. So
 * {@code schedule(20, ...)} runs on the 21st tick after it was scheduled.
 */
public final class Schedule {
    private static final class Task {
        private int ticks;
        private final Runnable callback;

        private Task(int ticks, Runnable callback) {
            this.ticks = ticks;
            this.callback = callback;
        }
    }

    private static final List<Task> scheduledClient = new ArrayList<>();

    private Schedule() {
    }

    public static void schedule(int ticks, Runnable callback) {
        if (ticks < 0) {
            throw new IllegalArgumentException("ticks must be >= 0");
        }
        scheduledClient.add(new Task(ticks, callback));
    }

    /** START_CLIENT_TICK, before the features that schedule (kittycat registers it first). */
    public static void tickClient(Minecraft mc) {
        List<Task> due = new ArrayList<>();
        Iterator<Task> it = scheduledClient.iterator();
        while (it.hasNext()) {
            Task task = it.next();
            int ticks = task.ticks;
            task.ticks = ticks - 1;
            if (ticks <= 0) {
                due.add(task);
                it.remove();
            }
        }
        for (Task task : due) {
            mc.execute(task.callback);
        }
    }
}
