package dev.cloudfl4re.monokit;

import dev.cloudfl4re.monokit.command.MonoCommand;
import dev.cloudfl4re.monokit.command.MonoCompletion;
import dev.cloudfl4re.monokit.config.MessageCatalog;
import dev.cloudfl4re.monokit.listener.FixtureListener;
import dev.cloudfl4re.monokit.listener.PlayerListener;
import dev.cloudfl4re.monokit.network.PluginWire;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import dev.cloudfl4re.monokit.util.TaskScheduler;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

public final class MonoKit extends JavaPlugin {
    private TaskScheduler scheduler;
    private ServerRuntime runtime;
    @Override public void onEnable(){
        scheduler=new TaskScheduler(this);
        MessageCatalog messages=null;
        try{
            messages=new MessageCatalog(getDataFolder().toPath());
            getServer().getMessenger().registerOutgoingPluginChannel(this,PluginWire.CHANNEL);
            runtime=new ServerRuntime(this,scheduler,messages);
            getServer().getMessenger().registerIncomingPluginChannel(this, PluginWire.SYNC_CHANNEL,
                    (channel, player, data) -> {
                        if (data.length == 1 && (data[0] == 0 || data[0] == 1)) runtime.syncViewer(player, data[0] == 1);
                    });
            getServer().getPluginManager().registerEvents(new FixtureListener(runtime,scheduler),this);
            getServer().getPluginManager().registerEvents(new PlayerListener(runtime,scheduler),this);
            var command=java.util.Objects.requireNonNull(getCommand("monokit"));
            command.setExecutor(new MonoCommand(runtime));command.setTabCompleter(new MonoCompletion());
            scheduler.repeat(runtime::tick);
            for(var player:getServer().getOnlinePlayers())runtime.login(player);
        }catch(Exception exception){
            getLogger().severe(messages==null?"MonoKit: messages.json: "+exception.getMessage():messages.text("startup_failed",exception.getMessage()));
            getServer().getPluginManager().disablePlugin(this);
        }
    }
    @Override public void onDisable(){
        if(scheduler!=null)scheduler.close();
        if(runtime!=null){runtime.close();runtime=null;}
        HandlerList.unregisterAll(this);
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }
}
