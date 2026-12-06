package dev.cloudfl4re.monokit.listener;

import dev.cloudfl4re.monokit.network.PluginWire;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import dev.cloudfl4re.monokit.util.TaskScheduler;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;

public final class PlayerListener implements Listener {
    private final ServerRuntime runtime;
    private final TaskScheduler scheduler;
    public PlayerListener(ServerRuntime runtime,TaskScheduler scheduler){this.runtime=runtime;this.scheduler=scheduler;}
    @EventHandler public void registered(PlayerRegisterChannelEvent event){if(event.getChannel().equals(PluginWire.CHANNEL))scheduler.later(() -> runtime.login(event.getPlayer()));}
    @EventHandler public void unregistered(PlayerUnregisterChannelEvent event){if(event.getChannel().equals(PluginWire.CHANNEL))runtime.logout(event.getPlayer().getUniqueId());}
    @EventHandler public void joined(PlayerJoinEvent event){scheduler.later(() -> runtime.login(event.getPlayer()));}
    @EventHandler public void left(PlayerQuitEvent event){runtime.logout(event.getPlayer().getUniqueId());}
    @EventHandler public void changed(PlayerChangedWorldEvent event){runtime.logout(event.getPlayer().getUniqueId());scheduler.later(() -> runtime.login(event.getPlayer()));}
}
