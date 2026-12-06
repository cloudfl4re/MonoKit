package dev.cloudfl4re.monokit.util;

import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class TaskScheduler implements AutoCloseable {
    private final JavaPlugin plugin;
    public TaskScheduler(JavaPlugin plugin) { this.plugin = plugin; }
    public BukkitTask repeat(Runnable task) { return plugin.getServer().getScheduler().runTaskTimer(plugin, task, 1, 1); }
    public void later(Runnable task) { plugin.getServer().getScheduler().runTaskLater(plugin, task, 1); }
    public void execute(Runnable task) { plugin.getServer().getScheduler().runTask(plugin, task); }
    public void async(Runnable task) { plugin.getServer().getScheduler().runTaskAsynchronously(plugin, task); }
    @Override public void close() { plugin.getServer().getScheduler().cancelTasks(plugin); }
}
