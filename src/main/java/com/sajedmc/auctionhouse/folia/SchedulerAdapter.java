package com.sajedmc.auctionhouse.folia;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Paper / Folia-aware scheduler abstraction.
 * Uses Paper's GlobalRegionScheduler, RegionScheduler, EntityScheduler, and AsyncScheduler
 * so tasks execute on the proper thread context without unsafe cross-region mutations.
 */
public final class SchedulerAdapter {

    private final Plugin plugin;
    private final boolean foliaRuntime;
    private final boolean mockBukkitRuntime;

    public SchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
        this.foliaRuntime = detectFolia();
        this.mockBukkitRuntime = detectMockBukkit();
    }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    /**
     * MockBukkit exposes Paper's scheduler APIs but does not advance server/entity
     * ticks unless a test explicitly drives them. Transaction tests await futures
     * synchronously, so waiting for those ticks would deadlock the test thread.
     * Keep this detection optional: MockBukkit is a test-only dependency and is
     * never present on a normal Paper/Folia server.
     */
    private static boolean detectMockBukkit() {
        try {
            Class.forName("org.mockbukkit.mockbukkit.MockBukkit", false,
                    SchedulerAdapter.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public boolean isFoliaRuntime() {
        return foliaRuntime;
    }

    public void runAsync(Runnable task) {
        if (mockBukkitRuntime) {
            // MockBukkit's async scheduler uses real worker threads. Running the
            // callback on the calling test thread makes ordinary tests deterministic;
            // concurrency tests can still invoke the operation from their own workers.
            task.run();
            return;
        }
        Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run());
    }

    public ScheduledTask runAsyncAtFixedRate(Runnable task, long initialDelayMs, long periodMs) {
        if (mockBukkitRuntime) {
            // Do not start background loops in unit tests. ExpirationService.stop()
            // already treats a null ScheduledTask as "nothing scheduled".
            return null;
        }
        return Bukkit.getAsyncScheduler().runAtFixedRate(
                plugin,
                scheduled -> task.run(),
                initialDelayMs,
                periodMs,
                TimeUnit.MILLISECONDS
        );
    }

    public void runGlobal(Runnable task) {
        if (mockBukkitRuntime) {
            task.run();
            return;
        }
        Bukkit.getGlobalRegionScheduler().run(plugin, scheduled -> task.run());
    }

    public ScheduledTask runGlobalAtFixedRate(Runnable task, long initialDelayTicks, long periodTicks) {
        if (mockBukkitRuntime) {
            return null;
        }
        return Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                plugin,
                scheduled -> task.run(),
                Math.max(1L, initialDelayTicks),
                Math.max(1L, periodTicks)
        );
    }

    public void runAtLocation(Location location, Runnable task) {
        if (mockBukkitRuntime || location == null || location.getWorld() == null) {
            runGlobal(task);
            return;
        }
        Bukkit.getRegionScheduler().run(plugin, location, scheduled -> task.run());
    }

    public void runForEntity(Entity entity, Runnable task) {
        runForEntity(entity, task, null);
    }

    public void runForEntity(Entity entity, Runnable task, Runnable retiredCallback) {
        if (entity == null) {
            return;
        }
        if (mockBukkitRuntime) {
            task.run();
            return;
        }
        entity.getScheduler().run(plugin, scheduled -> task.run(), retiredCallback);
    }

    public void runForEntityDelayed(Entity entity, Runnable task, long delayTicks) {
        if (entity == null) {
            return;
        }
        if (mockBukkitRuntime) {
            // Tests do not advance entity ticks; execute the callback deterministically.
            task.run();
            return;
        }
        entity.getScheduler().runDelayed(plugin, scheduled -> task.run(), null, Math.max(1L, delayTicks));
    }

    public void cancelAllTasks() {
        // No tasks are created by this adapter in MockBukkit mode.
        // Calling its Paper scheduler implementations during plugin teardown can
        // throw UnimplementedOperationException and leave the global mock server set.
        if (mockBukkitRuntime) {
            return;
        }
        Bukkit.getAsyncScheduler().cancelTasks(plugin);
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
    }

    public void runAsyncWithResult(java.util.function.Supplier<?> unused) {
        // Marker avoided; prefer runAsync + runForEntity/runGlobal callbacks.
    }

    public void acceptOnEntity(Entity entity, Consumer<Entity> action) {
        runForEntity(entity, () -> action.accept(entity));
    }
}
