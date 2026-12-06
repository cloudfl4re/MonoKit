package dev.cloudfl4re.monokit.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.network.PluginWire;
import dev.cloudfl4re.monokit.network.RenderUpdate;
import dev.cloudfl4re.monokit.network.UdpServer;
import dev.cloudfl4re.monokit.network.UdpSession;
import dev.cloudfl4re.monokit.service.FixtureManager;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class SubscriptionManager {
    private final JavaPlugin plugin;
    private final UdpServer udp;
    private final FixtureManager fixtures;
    private final HashMap<UUID,Viewer> viewers=new HashMap<>();
    private long generation;
    public SubscriptionManager(JavaPlugin plugin,UdpServer udp,FixtureManager fixtures){this.plugin=plugin;this.udp=udp;this.fixtures=fixtures;}
    public void login(Player player,ServerSettings.Snapshot settings){
        if (!listens(player) || viewers.containsKey(player.getUniqueId())) return;
        sendSession(player, viewer(player).session, settings);
    }
    public void sync(Player player, ServerSettings.Snapshot settings, boolean directory) {
        if (!listens(player)) return;
        Viewer viewer = viewer(player);
        long now = System.nanoTime();
        if (viewer.lastSync != 0 && now - viewer.lastSync < 2_000_000_000L) return;
        viewer.lastSync = now;
        if (directory) {
            viewer.directory = null;
            viewer.sentFollow.clear();
        }
        sendSession(player, viewer.session, settings);
    }
    private static boolean listens(Player player) {
        return player.isOnline() && player.getListeningPluginChannels().contains(PluginWire.CHANNEL);
    }
    private Viewer viewer(Player player) {
        return viewers.computeIfAbsent(player.getUniqueId(), id -> new Viewer(udp.create(id, player.getName())));
    }
    private void sendSession(Player player, UdpSession session, ServerSettings.Snapshot settings) {
        var message=new JsonObject();message.addProperty("type","session");message.addProperty("version",3);
        message.addProperty("id",session.id.toString());message.addProperty("key",java.util.Base64.getEncoder().encodeToString(session.key));
        message.addProperty("lastClientSequence",session.clientSequence);
        message.addProperty("host",settings.advertisedHost());message.addProperty("port",settings.advertisedPort());
        message.addProperty("ws",settings.wsEndpoint());send(player,message);
    }
    public void logout(UUID id){udp.remove(id);viewers.remove(id);}
    public void update(int range){
        for(var player:Bukkit.getOnlinePlayers()){
            var viewer=viewers.get(player.getUniqueId());if(viewer==null)continue;
            String dimension=player.getWorld().getKey().toString();var position=player.getLocation();
            var visible=fixtures.all().stream().filter(f -> f.loaded&&f.dimension.equals(dimension)&&
                    square(f.x+.5-position.getX())+square(f.y+.5-position.getY())+square(f.z+.5-position.getZ())<=(double)range*range).toList();
            var ids=visible.stream().map(f -> f.id).toList();
            boolean directoryResent=false;
            if(!ids.equals(viewer.directory)){
                directoryResent=true;
                viewer.sentFollow.clear();
                long batch=++generation;
                for(int offset=0;offset<Math.max(1,visible.size());offset+=32){
                    var message=new JsonObject();message.addProperty("type","fixtures");message.addProperty("generation",batch);
                    message.addProperty("reset",offset==0);message.addProperty("last",offset+32>=visible.size());
                    var entries=new JsonArray();
                    for(int i=offset;i<Math.min(offset+32,visible.size());i++){
                        var f=visible.get(i);var value=new JsonObject();
                        String follow=f.state.followTarget()==null?"":f.state.followTarget();
                        value.addProperty("id",f.id.toString());
                        value.addProperty("kind",f.kind);value.addProperty("facing",f.facing);
                        value.addProperty("x",f.x);value.addProperty("y",f.y);value.addProperty("z",f.z);
                        value.addProperty("follow",follow);
                        entries.add(value);
                        if(f.type()==FixtureKind.FOLLOW)viewer.sentFollow.put(f.id,follow);
                    }
                    message.add("entries",entries);send(player,message);
                }
                viewer.directory=ids;
            }
            if(!directoryResent){
                for(var f:visible){
                    if(f.type()!=FixtureKind.FOLLOW)continue;
                    String target=f.state.followTarget()==null?"":f.state.followTarget();
                    if(!target.equals(viewer.sentFollow.get(f.id))){
                        var message=new JsonObject();
                        message.addProperty("type","follow");
                        message.addProperty("id",f.id.toString());
                        message.addProperty("target",target);
                        send(player,message);
                        viewer.sentFollow.put(f.id,target);
                    }
                }
            }
            viewer.session.updates=visible.stream().map(f -> new RenderUpdate(f.id,fixtures.renderState(f))).toList();
        }
    }
    private static double square(double value){return value*value;}
    private void send(Player player,JsonObject value){player.sendPluginMessage(plugin,PluginWire.CHANNEL,PluginWire.encode(value.toString()));}
    public void clear(){viewers.clear();}

    private static final class Viewer {
        final UdpSession session;
        List<UUID> directory;
        final HashMap<UUID, String> sentFollow = new HashMap<>();
        long lastSync;

        Viewer(UdpSession session) { this.session = session; }
    }
}
