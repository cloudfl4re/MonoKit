package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import org.bukkit.command.CommandSender;

public final class CommandAccess {
    private CommandAccess(){}
    public static boolean allowed(CommandSender sender,ServerRuntime runtime){
        if(sender.hasPermission("monokit.admin"))return true;
        runtime.message(sender,"denied");return false;
    }
}
