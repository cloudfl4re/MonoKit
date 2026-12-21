package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public final class MonoCommand implements CommandExecutor {
    private final ServerRuntime runtime;
    private final GiveCommand give;
    private final PlaceCommand place;
    private final ConsoleCommand console;
    private final SpeakerCommand speaker;
    private final MicCommand mic;
    private final ShowCommand show;
    public MonoCommand(ServerRuntime runtime){this.runtime=runtime;give=new GiveCommand(runtime);place=new PlaceCommand(runtime);console=new ConsoleCommand(runtime);speaker=new SpeakerCommand(runtime);mic=new MicCommand(runtime);show=new ShowCommand(runtime);}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!CommandAccess.allowed(sender,runtime))return true;
        try{
            switch(args.length==0?"help":args[0].toLowerCase(java.util.Locale.ROOT)){
                case "status" -> runtime.status(sender);
                case "reload" -> runtime.reload(sender);
                case "give" -> give.execute(sender,args);
                case "place" -> place.execute(sender,args);
                case "console" -> console.execute(sender,args);
                case "speaker" -> speaker.execute(sender,args);
                case "mic" -> mic.execute(sender,args);
                case "show" -> show.execute(sender,args);
                default -> runtime.message(sender,"usage");
            }
        }catch(IllegalArgumentException exception){
            String key=exception.getMessage();
            runtime.message(sender,java.util.Set.of("invalid","occupied","fixture_limit","chunk_unloaded","player_required","not_found","stage_not_found","fixture_unbound","stage_mismatch","show_busy","show_idle","show_targets","pyro_unavailable").contains(key==null?"":key)?key:"invalid");
        }
        return true;
    }
}
