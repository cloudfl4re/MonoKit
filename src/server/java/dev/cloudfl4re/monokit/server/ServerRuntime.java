package dev.cloudfl4re.monokit.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.config.MessageCatalog;
import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.network.UdpServer;
import dev.cloudfl4re.monokit.persistence.ConsoleStorage;
import dev.cloudfl4re.monokit.persistence.SaveCoordinator;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.persistence.ShowStorage;
import dev.cloudfl4re.monokit.persistence.StageShowStorage;
import dev.cloudfl4re.monokit.show.ShowLibrary;
import dev.cloudfl4re.monokit.show.ShowManager;
import dev.cloudfl4re.monokit.service.*;
import dev.cloudfl4re.monokit.util.TaskScheduler;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class ServerRuntime implements AutoCloseable {
    private final JavaPlugin plugin;
    private final TaskScheduler scheduler;
    private final MessageCatalog messages;
    private final ServerSettings config;
    private volatile ServerSettings.Snapshot settings;
    private final ShowStorage storage;
    private final ConsoleStorage consoleStorage;
    private final ShowDocument document;
    private final FixtureManager fixtures;
    private final SceneManager scenes;
    private final StageManager stages;
    private final FixtureItems items;
    private final FixtureWorld world;
    private final BinderSelections binderSelections = new BinderSelections();
    private final VoiceBridgeClient voiceBridge;
    private final PyroBridgeClient pyroBridge;
    private long syncedPyroRevision = -1;
    private final MicrophoneManager microphones;
    private final UdpServer udp;
    private final SubscriptionManager subscriptions;
    private final SaveCoordinator saves;
    private final WebService web=new WebService();
    private final SharedConsoleRegistry sharedConsoles=new SharedConsoleRegistry();
    private final ConsoleDispatcher dispatcher;
    private final ConsoleSnapshot snapshot;
    private final ShowManager shows;
    private final ArrayBlockingQueue<Command> commands=new ArrayBlockingQueue<>(256);
    private volatile String published;
    private volatile boolean closed;
    private boolean dirty=true;
    private long lastPublishedSharedVersion=-1;
    private long lastFlushedFixtureRevision=-1;
    private int ticks;
    public ServerRuntime(JavaPlugin plugin,TaskScheduler scheduler,MessageCatalog messages) throws Exception {
        this.plugin=plugin;this.scheduler=scheduler;this.messages=messages;
        config=new ServerSettings(plugin);settings=config.read();
        var directory=plugin.getDataFolder().toPath();
        var data=directory.resolve("data");Files.createDirectories(data);
        storage=new ShowStorage(data);document=storage.load();fixtures=new FixtureManager(document);
        consoleStorage=new ConsoleStorage(data,error -> plugin.getLogger().warning("consoles.json: " + error));
        try { sharedConsoles.loadPersisted(consoleStorage.load()); } catch (Exception exception) { plugin.getLogger().warning("consoles.json: " + exception.getMessage()); }
        items=new FixtureItems(plugin,messages);world=new FixtureWorld(fixtures,items,this::changed);
        scenes=new SceneManager(document,fixtures);
        stages=new StageManager(document,fixtures,scenes,sharedConsoles);
        voiceBridge=new VoiceBridgeClient(plugin.getLogger());
        pyroBridge = new PyroBridgeClient(plugin.getLogger());
        microphones=new MicrophoneManager(document,fixtures,stages,items,voiceBridge,this::changed,(p,key) -> message(p,key));
        var library = new ShowLibrary(scheduler, new StageShowStorage(data), stages::exists);
        shows = new ShowManager(library, fixtures, stages, scenes, pyroBridge);
        snapshot = new ConsoleSnapshot(shows, pyroBridge);
        stages.setOnDeleteStage(stage -> {
            shows.removeStage(stage);
            microphones.unbindStage(stage);
            pyroBridge.onStageDeleted(stage);
        });
        for(var level:Bukkit.getWorlds())for(var chunk:level.getLoadedChunks())world.load(chunk);
        UdpServer startedUdp = null;
        if (settings.udpEnabled()) {
            try {
                startedUdp = new UdpServer(settings.udpBind(), settings.udpPort(), error -> plugin.getLogger().severe(messages.text("udp_failed", error)));
            } catch (java.io.IOException exception) {
                plugin.getLogger().warning(messages.text("udp_fallback", exception.getMessage()));
            }
        } else {
            plugin.getLogger().info(messages.text("udp_disabled"));
        }
        udp = startedUdp;
        subscriptions=new SubscriptionManager(plugin,udp,fixtures,microphones);
        dispatcher=new ConsoleDispatcher(fixtures,world,new GroupManager(document,fixtures),scenes,stages,microphones,sharedConsoles,items,messages,subscriptions,() -> settings,this::changed,pyroBridge,scheduler);
        saves=new SaveCoordinator(storage,error -> plugin.getLogger().severe(messages.text("save_failed",error)));
        syncPyroStages();
        publish();
        web.start(java.nio.file.Path.of("lib/monokit"),settings,() -> published,this::enqueue,() -> settings.wsSecret(),error -> plugin.getLogger().severe(messages.text("gateway_failed",error)));
        var logger = plugin.getLogger();
        var stageIds = stages.all().stream().map(stage -> stage.id().toString()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        library.load(stageIds, file -> logger.warning(messages.text("show_load_failed", file)));
        plugin.getLogger().info(messages.text("started",settings.webBind(),settings.webPort(),udpPortLabel(),settings.wsSecret()));
        pyroBridge.registerStageMutator(this::mutateStage);
    }
    private void syncPyroStages() {
        long revision = stages.revision();
        if (revision == syncedPyroRevision || !pyroBridge.available()) return;
        pyroBridge.syncStages(stages.all().stream()
                .map(stage -> new Object[]{stage.id().toString(), stage.name(), stage.createdAt()}).toList());
        syncedPyroRevision = revision;
    }
    private Object[] mutateStage(Object[] args) {
        if (closed || !scheduler.isServerThread()) return new Object[]{false, "", "pyro_unavailable"};
        if (args == null || args.length < 2 || !(args[0] instanceof String op)) return new Object[]{false, "", "invalid"};
        String id = args[1] instanceof String value ? value : "";
        String name = args.length > 2 && args[2] instanceof String value ? value : null;
        try {
            Stage result = switch (op) {
                case "create" -> stages.create(args.length == 2 ? id : name);
                case "rename" -> stages.rename(stages.require(id).id(), name);
                case "delete" -> stages.delete(stages.require(id).id()).stage();
                default -> throw new IllegalArgumentException("invalid");
            };
            changed();
            syncPyroStages();
            return new Object[]{true, result.id().toString(), result.name()};
        } catch (IllegalArgumentException failure) {
            return new Object[]{false, "", failure.getMessage()};
        }
    }
    private void enqueue(String request,Consumer<String> reply){
        if(closed||!commands.offer(new Command(request,reply))){
            var result=new JsonObject();result.addProperty("type","result");
            try{var id=JsonParser.parseString(request).getAsJsonObject().get("requestId");if(id!=null&&id.isJsonPrimitive())result.add("requestId",id);}catch(RuntimeException ignored){}
            result.addProperty("ok",false);result.addProperty("message",messages.text("queue_full"));reply.accept(result.toString());
        }
    }
    public void tick(){
        if(closed)return;
        for(int count=0;count<32;count++){var command=commands.poll();if(command==null)break;dispatcher.execute(command.request(),shows,command.reply());syncPyroStages();}
        pyroBridge.clearDisconnectedSessions(web::connected);
        syncPyroStages();
        shows.tick();
        fixtures.updateFollowTargets();
        if (ticks % 5 == 0) world.reconcileLoaded();
        microphones.tick();
        subscriptions.update(settings.viewRange());
        long fixtureRev = fixtures.revision();
        if (udp != null && fixtureRev != lastFlushedFixtureRevision) {
            lastFlushedFixtureRevision = fixtureRev;
            udp.flushNow();
        }
        ticks++;
        long sharedVer = sharedConsoles.version();
        if(ticks%4==0||sharedVer!=lastPublishedSharedVersion){lastPublishedSharedVersion=sharedVer;publish();}
        if(dirty&&ticks%20==0){saves.submit(storage.encode(document));dirty=false;}
        if(ticks%20==0&&sharedConsoles.consumePersistedDirty()){
            consoleStorage.submit(sharedConsoles.encodePersisted());
        }
    }
    private void publish(){published=snapshot.encode(document,fixtures,stages,microphones,sharedConsoles,subscriptions,web.status(),subscriptions.udpAvailable()?settings.udpPort():0);}
    public void changed(){dirty=true;}
    public void login(Player player){if(!closed)subscriptions.login(player,settings);}
    public void syncViewer(Player player, boolean directory){if(!closed)subscriptions.sync(player,settings,directory);}
    public void requestBridgeFallback(Player player, boolean directory, long clientTime){if(!closed)subscriptions.requestBridgeFallback(player,settings,directory,clientTime);}
    public void logout(UUID id){binderSelections.take(id);microphones.releasePlayer(id);subscriptions.logout(id);}
    public BinderSelections binderSelections(){return binderSelections;}
    public FixtureItems items(){return items;}
    public FixtureManager fixtures(){return fixtures;}
    public StageManager stages(){return stages;}
    public ShowManager shows(){return shows;}
    public MicrophoneManager microphones(){return microphones;}
    public FixtureWorld world(){return world;}
    public ServerSettings.Snapshot settings(){return settings;}
    public void message(CommandSender sender,String key,Object...args){
        var formatter=web.formatter();String text=messages.text(key,args);
        sender.sendMessage(formatter==null?text.replaceAll("<[^>]+>",""):formatter.legacy(text));
    }
    private String udpPortLabel() {
        return subscriptions.udpAvailable() ? String.valueOf(settings.udpPort()) : messages.text("udp_port_disabled");
    }
    public void status(CommandSender sender){
        var statuses = subscriptions.viewerStatuses();
        long udpOnline = statuses.stream().filter(s -> "udp".equals(s.transport())).count();
        long bridgeOnline = statuses.stream().filter(s -> "bridge".equals(s.transport())).count();
        long online = udpOnline + bridgeOnline;
        String audience = bridgeOnline > 0
                ? online + "/" + statuses.size() + " (UDP " + udpOnline + ", MC " + bridgeOnline + ")"
                : online + "/" + statuses.size();
        message(sender,"status",fixtures.all().size(),audience,web.status(),udpPortLabel());
    }
    public void console(CommandSender sender){
        if(sender instanceof Player player&&player.getListeningPluginChannels().contains(dev.cloudfl4re.monokit.network.PluginWire.CHANNEL)){
            var message=new JsonObject();
            message.addProperty("type","console");
            message.addProperty("ws",settings.wsEndpoint());
            message.addProperty("key",settings.wsSecret());
            player.sendPluginMessage(plugin,dev.cloudfl4re.monokit.network.PluginWire.CHANNEL,dev.cloudfl4re.monokit.network.PluginWire.encode(message.toString()));
        }
        message(sender,"console",settings.wsEndpoint(),settings.wsSecret());
    }
    public void reload(CommandSender sender){
        scheduler.async(() -> {
            ServerSettings.Snapshot loaded;String error=null;
            try{loaded=config.reload();messages.reload();}catch(Exception exception){loaded=null;error=exception.getMessage();}
            var next=loaded;String failure=error;
            if(!closed)scheduler.execute(() -> {
                if(closed)return;
                if(next!=null){binderSelections.clear();var old=settings;settings=new ServerSettings.Snapshot(old.webBind(),old.webPort(),next.wsEndpoint(),old.udpEnabled(),old.udpBind(),old.udpPort(),next.advertisedHost(),next.advertisedPort(),next.viewRange(),next.fixtureLimit(),next.wsSecret());message(sender,"reloaded");}
                else message(sender,"reload_failed",failure);
            });
        });
    }
    @Override public void close(){
        closed=true;
        binderSelections.clear();
        shows.close();
        pyroBridge.close();
        consoleStorage.submit(sharedConsoles.encodePersisted());
        consoleStorage.close();
        web.close();if(udp!=null)udp.close();commands.clear();microphones.close();subscriptions.clear();world.close();saves.submit(storage.encode(document));saves.close();
    }
    private record Command(String request,Consumer<String> reply){}
}
