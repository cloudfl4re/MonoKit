package dev.cloudfl4re.monokit.util;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class TaskScheduler implements AutoCloseable {
    private static final boolean FOLIA = detectFolia();
    private final JavaPlugin plugin;
    private volatile Thread globalOwner;
    public TaskScheduler(JavaPlugin plugin) { this.plugin = plugin; }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false, TaskScheduler.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public static boolean isFolia() { return FOLIA; }

    public boolean isServerThread() {
        return isFolia() ? Thread.currentThread() == globalOwner : Bukkit.isPrimaryThread();
    }

    private void runGlobal(Runnable task) {
        globalOwner = Thread.currentThread();
        try {
            task.run();
        } finally {
            globalOwner = null;
        }
    }

    public BukkitTask repeat(Runnable task) {
        if (!isFolia()) return Bukkit.getScheduler().runTaskTimer(plugin, task, 1, 1);
        var handle = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, ignored -> runGlobal(task), 1, 1);
        return new BukkitTask() {
            @Override public int getTaskId() { return -1; }
            @Override public JavaPlugin getOwner() { return plugin; }
            @Override public boolean isSync() { return true; }
            @Override public boolean isCancelled() { return handle.isCancelled(); }
            @Override public void cancel() { handle.cancel(); }
        };
    }

    public void later(Entity entity, Runnable task) {
        later(entity, task, null);
    }

    public void later(Entity entity, Runnable task, Runnable retired) {
        if (!isFolia()) {
            later(task);
        } else if (entity.getScheduler().runDelayed(plugin, ignored -> task.run(), retired, 1) == null && retired != null) {
            retired.run();
        }
    }

    public void later(Chunk chunk, Runnable task) {
        if (isFolia()) Bukkit.getRegionScheduler().runDelayed(plugin, chunk.getWorld(), chunk.getX(), chunk.getZ(), ignored -> task.run(), 1);
        else later(task);
    }

    public void later(Runnable task) {
        if (isFolia()) Bukkit.getGlobalRegionScheduler().runDelayed(plugin, ignored -> runGlobal(task), 1);
        else Bukkit.getScheduler().runTaskLater(plugin, task, 1);
    }

    public void execute(Runnable task) {
        if (isFolia()) Bukkit.getGlobalRegionScheduler().execute(plugin, () -> runGlobal(task));
        else Bukkit.getScheduler().runTask(plugin, task);
    }

    public void async(Runnable task) {
        if (isFolia()) Bukkit.getAsyncScheduler().runNow(plugin, ignored -> task.run());
        else Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override public void close() {
        if (isFolia()) {
            Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
            Bukkit.getAsyncScheduler().cancelTasks(plugin);
        } else Bukkit.getScheduler().cancelTasks(plugin);
    }
}
