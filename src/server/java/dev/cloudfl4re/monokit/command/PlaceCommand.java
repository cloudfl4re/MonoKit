package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

public final class PlaceCommand {
    private final ServerRuntime runtime;
    public PlaceCommand(ServerRuntime runtime){this.runtime=runtime;}
    public void execute(CommandSender sender,String[] args){
        if(args.length<6||args.length>7)throw new IllegalArgumentException("invalid");
        var kind=FixtureKind.valueOf(args[1].toUpperCase(java.util.Locale.ROOT));
        if(!kind.hasBlockItem())throw new IllegalArgumentException("invalid");
        var world=Bukkit.getWorld(args[2]);if(world==null)throw new IllegalArgumentException("not_found");
        int x=Integer.parseInt(args[3]),y=Integer.parseInt(args[4]),z=Integer.parseInt(args[5]);
        String facing=args.length==7?args[6]:"north";
        var allowed=kind.isStraightTruss()
                ?java.util.Set.of("north","south","east","west","up","down")
                :java.util.Set.of("north","south","east","west");
        if(!allowed.contains(facing)||y<world.getMinHeight()||y>=world.getMaxHeight())throw new IllegalArgumentException("invalid");
        if(!world.isChunkLoaded(x>>4,z>>4))throw new IllegalArgumentException("chunk_unloaded");
        var block=world.getBlockAt(x,y,z);if(!block.getType().isAir())throw new IllegalArgumentException("occupied");
        if (!runtime.world().place(block,kind,facing,runtime.settings().fixtureLimit())) throw new IllegalArgumentException("occupied");
        runtime.message(sender,"placed",args[1],x,y,z);
    }
}
