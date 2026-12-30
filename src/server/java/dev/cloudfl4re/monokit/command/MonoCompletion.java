package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

public final class MonoCompletion implements TabCompleter {
    private final ServerRuntime runtime;
    public MonoCompletion() { this(null); }
    public MonoCompletion(ServerRuntime runtime) { this.runtime = runtime; }
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
        if(!sender.hasPermission("monokit.admin"))return List.of();
        List<String> values=List.of();
        String sub=args.length>0?args[0].toLowerCase(Locale.ROOT):"";
        if(args.length==1)values=List.of("status","reload","give","place","console","speaker","mic","show");
        else if(sub.equals("show"))values=ShowCompletion.values(runtime,args);
        else if(args.length==2&&sub.equals("console"))values=Bukkit.getOnlinePlayers().stream().map(org.bukkit.entity.Player::getName).toList();
        else if(args.length==2&&sub.equals("speaker"))values=List.of("info","channel","toggle","bind","gain","range");
        else if(args.length==3&&sub.equals("speaker")){
            String act=args[1].toLowerCase(Locale.ROOT);
            if(act.equals("channel"))values=List.of("left","right","mono");
            else if(act.equals("bind"))values=List.of("auto");
            else if(act.equals("gain"))values=List.of("50","100","150","200");
            else if(act.equals("range"))values=List.of("28","32","64","72","88","96","128");
        }
        else if(args.length==2&&sub.equals("mic"))values=List.of("give","bind","toggle","monitor","lock","kick","gain");
        else if(args.length==3&&sub.equals("mic")){
            String act=args[1].toLowerCase(Locale.ROOT);
            if(act.equals("gain"))values=List.of("50","100","150","200");
            else if(act.equals("bind"))values=List.of("clear");
        }
        else if(args.length==4&&sub.equals("mic")&&args[1].equalsIgnoreCase("give"))values=Bukkit.getOnlinePlayers().stream().map(org.bukkit.entity.Player::getName).toList();
        else if(args.length==2&&sub.equals("give")){values=List.of("profile","follow","laser","q7","line","truss_1","truss_2","truss_3","truss","truss_corner","short_speaker","long_speaker","stack_speaker","sub_speaker","speaker","mic_stand","handheld_mic","wrench");}
        else if(args.length==2&&sub.equals("place")){values=List.of("profile","follow","laser","q7","line","truss_1","truss_2","truss_3","truss","truss_corner","short_speaker","long_speaker","stack_speaker","sub_speaker","speaker","mic_stand");}
        else if(args.length==3&&sub.equals("give"))values=Bukkit.getOnlinePlayers().stream().map(org.bukkit.entity.Player::getName).toList();
        else if(args.length==3&&sub.equals("place"))values=Bukkit.getWorlds().stream().map(org.bukkit.World::getName).toList();
        else if(args.length==4&&sub.equals("give"))values=List.of("1","8","16","64");
        else if(args.length>=4&&args.length<=6&&sub.equals("place")&&sender instanceof org.bukkit.entity.Player player){var pos=player.getLocation();values=List.of(Integer.toString(args.length==4?pos.getBlockX():args.length==5?pos.getBlockY():pos.getBlockZ()));}
        else if(args.length==7&&sub.equals("place"))values=List.of("truss","truss_1","truss_2","truss_3").contains(args[1].toLowerCase(Locale.ROOT))?List.of("north","east","south","west","up","down"):List.of("north","east","south","west");
        String prefix=args[args.length-1].toLowerCase(Locale.ROOT);return values.stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
