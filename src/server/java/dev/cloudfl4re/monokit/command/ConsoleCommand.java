package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

public final class ConsoleCommand {
    private final ServerRuntime runtime;
    public ConsoleCommand(ServerRuntime runtime){this.runtime=runtime;}
    public void execute(CommandSender sender,String[] args){
        if(args.length>2)throw new IllegalArgumentException("invalid");
        if(args.length==1){runtime.console(sender);return;}
        var player=Bukkit.getPlayerExact(args[1]);
        if(player==null)throw new IllegalArgumentException("player_required");
        runtime.console(player);
    }
}
