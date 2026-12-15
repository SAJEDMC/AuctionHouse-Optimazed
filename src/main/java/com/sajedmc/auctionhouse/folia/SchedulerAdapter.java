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

    public SchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
        this.foliaRuntime = detectFolia();
    }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public boolean isFoliaRuntime() {
        return foliaRuntime;
    }

    public void runAsync(Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run());
    }

    public ScheduledTask runAsyncAtFixedRate(Runnable task, long initialDelayMs, long periodMs) {
        return Bukkit.getAsyncScheduler().runAtFixedRate(
                plugin,
                scheduled -> task.run(),
                initialDelayMs,
                periodMs,
                TimeUnit.MILLISECONDS
        );
    }

    public void runGlobal(Runnable task) {
        Bukkit.getGlobalRegionScheduler().run(plugin, scheduled -> task.run());
    }

    public ScheduledTask runGlobalAtFixedRate(Runnable task, long initialDelayTicks, long periodTicks) {
        return Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                plugin,
                scheduled -> task.run(),
                Math.max(1L, initialDelayTicks),
                Math.max(1L, periodTicks)
        );
    }

    public void runAtLocation(Location location, Runnable task) {
        if (location == null || location.getWorld() == null) {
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
        entity.getScheduler().run(plugin, scheduled -> task.run(), retiredCallback);
    }

    public void runForEntityDelayed(Entity entity, Runnable task, long delayTicks) {
        if (entity == null) {
            return;
        }
        entity.getScheduler().runDelayed(plugin, scheduled -> task.run(), null, Math.max(1L, delayTicks));
    }

    public void cancelAllTasks() {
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
