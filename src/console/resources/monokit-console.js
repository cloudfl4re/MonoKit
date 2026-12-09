if (typeof monoBridge === "undefined") {
    Packages.dev.cloudfl4re.monokit.console.ConsoleHost.open();
} else {
this.monoConsole = (function () {
    let Core = Packages.arc.Core;
    let Runtime = Packages.com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
    let W = Packages.com.github.squi2rel.arcworld.WorldUI, Panel = Packages.com.github.squi2rel.arcworld.WorldPanel;
    let D = Packages.dev.cloudfl4re.monokit.console.ConsoleDrawables;
    let Group = Packages.arc.scene.ui.layout.WidgetGroup, Label = Packages.arc.scene.ui.Label;
    let TextButton = Packages.arc.scene.ui.TextButton, TextField = Packages.arc.scene.ui.TextField;
    let Slider = Packages.arc.scene.ui.Slider, ScrollPane = Packages.arc.scene.ui.ScrollPane;
    let Image = Packages.arc.scene.ui.Image, Color = Packages.arc.graphics.Color, Touchable = Packages.arc.scene.event.Touchable;
    let Align = Packages.arc.util.Align, InputListener = Packages.arc.scene.event.InputListener;

    let WIDTH = 1320, HEIGHT = 840;
    let instanceId = Number(monoHost.id());
    let displayNum = Number(monoHost.instanceNum());
    let isRemote = !!monoHost.isRemote();
    let ownerName = String(monoHost.ownerName() || "");
    let mainScene = Runtime.scene(), uiScene = W.backend().createScene(WIDTH, HEIGHT);
    let root = D.batchGroup(), body = D.batchGroup(), switcherGroup = D.batchGroup();
    let buttons = [], controls = [], swatches = [], colorWheels = [];

    let C = {
        well: 0x0a0a0b,
        bg: 0x0f0f10,
        panel: 0x151517,
        card: 0x1b1b1e,
        raised: 0x242428,
        hover: 0x2f2f34,
        press: 0x1c1c20,
        hairline: 0x2b2b30,
        strongBorder: 0x4a4a52,
        white: 0xf2f2f3,
        whiteBorder: 0xffffff,
        darkInk: "0d0d0f",
        ink: "f2f2f3",
        secondary: "a1a1aa",
        muted: "6e6e77",
        disabledInk: "52525b",
        ok: 0x4cc38a,
        okHex: "4cc38a",
        off: 0xe5484d,
        offHex: "e5484d"
    };
    let COLOR_CACHE = Object.create(null);
    function colorObj(hex) {
        let c = COLOR_CACHE[hex];
        if (!c) { c = Color.valueOf(hex); COLOR_CACHE[hex] = c; }
        return c;
    }
    function hexInt(hex) {
        return typeof hex === "number" ? hex : parseInt(hex, 16);
    }

    let D_SHELL = D.box(C.bg, C.hairline, 1, 16);
    let D_PANEL = D.box(C.panel, C.hairline, 1, 12);
    let D_CARD = D.box(C.card, C.hairline, 1, 10).highlight(true);
    let D_WELL = D.box(C.well, C.hairline, 1, 8);
    let D_CHIP = D.box(C.raised, C.hairline, 1, 8);
    let D_KEYCAP = D.box(C.card, C.strongBorder, 1, 4);
    let D_FIELD_BG = D.box(C.well, C.hairline, 1, 8).padX(10, 10);
    let D_FIELD_FOCUS = D.box(C.panel, C.white, 1, 8).padX(10, 10);
    let D_FIELD_SEL = D.solid(0x3f3f46, 2);
    let D_FIELD_CUR = D.solid(C.white, 1).minSize(2, 16);
    let D_TRACK_BG = D.track(0x27272c, 4);
    let D_TRACK_FILL = D.track(0xe4e4e7, 4);
    let D_KNOB = D.knob(0xffffff, 0x18181b, 14);
    let D_SCROLL_BG = D.solid(C.panel, 3).minSize(6, 6);
    let D_SCROLL_KNOB = D.solid(0x3a3a42, 3).minSize(6, 6);

    let KINDS = [
        { id: "profile", label: "聚光灯" },
        { id: "laser", label: "激光" },
        { id: "q7", label: "Q7 方灯" },
        { id: "line", label: "Line 条灯" },
        { id: "follow", label: "跟随灯" },
        { id: "speaker", label: "音响" },
        { id: "mic", label: "麦克风" }
    ];
    let DEFAULTS = {
        pan: 0, tilt: 0, angle: 8, length: 24, alpha: 204,
        beamCount: 7, fanAngle: 60, fanRoll: 0, thickness: 0.0625,
        "effect.amplitude": 45, "effect.freq": 0.15, "effect.rotateSpeed": 4,
        "effect.hsvSpeed": 3, "effect.phase": 0, "effect.saturation": 1,
        "effect.value": 1, "effect.strobeTicks": 4, "effect.breathePeriod": 3.0,
        "effect.flowSpeed": 4.0, "effect.flowWidth": 3.0, "effect.flowGap": 2.0,
        "speaker.gainPct": 100, "speaker.maxDistance": 64,
        "mic.gainPct": 100
    };
    let INT_KEYS = { beamCount: true, "effect.strobeTicks": true, alpha: true, "speaker.gainPct": true, "speaker.maxDistance": true, "mic.gainPct": true };

    let tabStates = {};
    KINDS.forEach(function (k) {
        tabStates[k.id] = { selected: [], focusedId: null, collapsed: {}, listScroll: 0, followScroll: 0 };
    });

    let state = {
        kind: KINDS[((displayNum - 1) % KINDS.length + KINDS.length) % KINDS.length].id,
        showConnection: false,
        serverVersion: 2,
        stageId: "",
        stages: [],
        fixtures: [],
        controllers: {},
        stageControllers: {},
        scenes: [],
        clients: [],
        players: [],
        host: String(monoHost.initialHost()),
        visible: true,
        disposed: false,
        reduced: false,
        locked: false,
        adjustedAt: 0,
        savedAt: 0,
        scenePage: 0,
        stageScroll: 0,
        address: "",
        authKey: "",
        stageNameDraft: ""
    };

    let fixturesById = Object.create(null);
    let stagesById = Object.create(null);
    let worldPanel = null, worldHandle = null, inputLease = null, listener = null, opening = 0;
    let lastSnapVer = -1, lastStatVer = -1, lastHostVer = -1, lastStructure = "", lastStagesKey = "", lastFollowKey = "", lastFollowSelKey = "", lastStatus = "", isConnected = false;
    let lastPublishedPoseKey = "", lastPublishedViewKey = "", lastPublishedId = "", lastSharedPushAt = 0, lastPoseCheckAt = 0, wasDraggingWorld = false, applyingRemote = false;
    let rebuild = true, refreshing = false;
    let lastScreenW = -1, lastScreenH = -1, lastReveal = -1;
    let pending = null, pendingSpeaker = null, pendingMic = null, pendingAt = 0, pendingDelay = null, pendingCtrlAt = 0;
    let requests = {}, confirmation = null, confirmationAt = 0, noticeUntil = 0;
    let heldStrobe = null, nextRenderStatus = 0;
    let listScrollPane = null, listScrollKind = "", stageScrollPane = null;
    let speakerScreenScrollPane = null, speakerTargetField = null, lastVideoScreensKey = "";
    let followScrollPane = null, followDistLabels = [], followStatusLabel = null, followStatusDotBox = null, followCountLabel = null;
    let followMode = "follow", followModeClearUntil = 0;
    let rhythmPanes = null, rhythmOverride = null;
    let titleLabel, statusBadge, statusDotBox, delaySlider, delayOut, connBtn, hostButton, noticeLabel, renderLabel, savedInfoLabel, grip;
    let sceneNameField, addressField, authKeyField, stageNameField, groupInputField, singleNameField, singleGroupField;
    let baseButtonStyle = uiScene.getStyle(TextButton.TextButtonStyle);

    function run(fn) { return new java.lang.Runnable({ run: fn }); }
    function add(parent, element, x, y, width, height) {
        element.setBounds(x, y, width, height);
        parent.addChild(element);
        return element;
    }
    function boxSurface(parent, x, y, width, height, drawable) {
        let element = new Image(drawable);
        element.setScaling(Packages.arc.util.Scaling.stretch);
        element.touchable = Touchable.disabled;
        add(parent, element, x, y, width, height);
        return element;
    }
    function text(parent, value, x, y, width, height, scale, hex, align) {
        let element = new Label(String(value), uiScene.getStyle(Label.LabelStyle));
        element.setFontScale(scale || 1);
        element.setColor(colorObj(hex || C.ink));
        element.setEllipsis(true);
        if (align !== undefined) element.setAlignment(align);
        element.touchable = Touchable.disabled;
        return add(parent, element, x, y, width, height);
    }
    function button(parent, title, x, y, width, height, action, opts) {
        opts = opts || {};
        let bg = opts.bg !== undefined ? opts.bg : C.raised;
        let activeBg = opts.activeBg !== undefined ? opts.activeBg : C.white;
        let border = opts.border !== undefined ? opts.border : C.hairline;
        let activeBorder = opts.activeBorder !== undefined ? opts.activeBorder : (opts.activeBg !== undefined ? opts.activeBg : C.whiteBorder);
        let hoverBorder = opts.hoverBorder !== undefined ? opts.hoverBorder : C.strongBorder;
        let radius = opts.radius !== undefined ? opts.radius : 8;
        let bw = opts.borderWidth === undefined ? 1 : opts.borderWidth;
        let element = opts.padlock
            ? D.lockButton(
                baseButtonStyle,
                bg, activeBg, border, activeBorder, hoverBorder,
                hexInt(opts.textColor || C.ink), hexInt(opts.activeText !== undefined ? opts.activeText : C.darkInk), hexInt(C.disabledInk),
                bw, radius, opts.highlight !== false)
            : D.actionButton(
                String(title), baseButtonStyle,
                bg, activeBg, border, activeBorder, hoverBorder,
                hexInt(opts.textColor || C.ink), hexInt(opts.activeText !== undefined ? opts.activeText : C.darkInk), hexInt(C.disabledInk),
                bw, radius, opts.highlight !== false, !!opts.primary,
                opts.fontScale || 0.86, opts.align || 0, !!opts.checkmark);
        add(parent, element, x, y, width, height);
        if (action) {
            element.clicked(run(function () {
                if (!opts.enabled || opts.enabled()) {
                    action();
                    syncButtons();
                }
            }));
        }
        if (opts.active || opts.enabled) {
            let entry = { element: element, active: opts.active || null, enabled: opts.enabled || null, lastEn: null, lastAct: null };
            buttons.push(entry);
        }
        return element;
    }
    function syncButtons() {
        for (let i = 0; i < buttons.length; i++) {
            let b = buttons[i];
            let en = !b.enabled || !!b.enabled();
            let act = !!(b.active && b.active());
            if (en !== b.lastEn) {
                b.lastEn = en;
                b.element.setDisabled(!en);
            }
            if (act !== b.lastAct) {
                b.lastAct = act;
                b.element.setActive(act);
            }
        }
    }
    function field(parent, value, placeholder, x, y, width, height, maxLen) {
        let style = new TextField.TextFieldStyle(uiScene.getStyle(TextField.TextFieldStyle));
        style.background = D_FIELD_BG;
        style.focusedBackground = D_FIELD_FOCUS;
        style.fontColor = colorObj(C.ink);
        style.messageFontColor = colorObj(C.muted);
        style.selection = D_FIELD_SEL;
        style.cursor = D_FIELD_CUR;
        let element = add(parent, new TextField(String(value || ""), style), x, y, width, height || 32);
        element.setMessageText(placeholder || "");
        element.setMaxLength(maxLen || 64);
        return element;
    }
    function scrollBox(parent, x, y, width, height, contentHeight) {
        let ch = Math.max(height, contentHeight);
        let inner = D.sizedBatchGroup(width - 8, ch);
        inner.setSize(width - 8, ch);
        let style = new ScrollPane.ScrollPaneStyle();
        style.vScroll = D_SCROLL_BG;
        style.vScrollKnob = D_SCROLL_KNOB;
        let pane = new ScrollPane(inner, style);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);
        pane.setOverscroll(false, false);
        pane.setFlickScroll(false);
        pane.setCancelTouchFocus(false);
        add(parent, pane, x, y, width, height);
        return { pane: pane, inner: inner, height: ch };
    }

    function notice(value, error) {
        if (!noticeLabel) return;
        noticeLabel.setText(String(value));
        noticeLabel.setColor(colorObj(error ? C.offHex : C.ink));
        noticeUntil = Date.now() + 5500;
    }
    function tab() { return tabStates[state.kind]; }
    function connected() { return isConnected; }
    function fixture(id) { return fixturesById[id]; }
    function currentStage() { return state.stageId ? (stagesById[state.stageId] || null) : null; }
    function hasBoundStage() { return !!currentStage(); }
    function canEditStage() { return connected() && hasBoundStage(); }
    function hasBeam(kind) { return kind === "profile" || kind === "follow" || kind === "laser"; }
    function isSpeakerKind(kind) { return kind === "short_speaker" || kind === "long_speaker" || kind === "stack_speaker" || kind === "speaker"; }
    function isMicKind(kind) { return kind === "mic_stand" || kind === "handheld_mic"; }
    function matchesTabKind(f, tabKind) {
        if (!f) return false;
        if (tabKind === "speaker") return isSpeakerKind(f.kind);
        if (tabKind === "mic") return isMicKind(f.kind);
        return f.kind === tabKind;
    }
    function micStateOf(f) {
        let m = f && f.microphone ? f.microphone : null;
        return {
            enabled: m ? !!m.enabled : false,
            locked: m ? !!m.locked : false,
            earMonitor: m ? !!m.earMonitor : false,
            gain: m && isFinite(Number(m.gain)) ? Number(m.gain) : 1.0,
            activeUserId: m && m.activeUserId ? String(m.activeUserId) : "",
            activeUserName: m && m.activeUserName ? String(m.activeUserName) : ""
        };
    }
    function micModelLabel(kind) {
        return kind === "handheld_mic" ? "无线麦克风" : "落地麦克风";
    }
    function micStatusColor(m) {
        if (m.locked) return 0xef4444;
        if (m.enabled && m.activeUserName) return 0x22c55e;
        if (m.enabled) return 0xa1a1aa;
        return 0x2c2c32;
    }
    function micStatusShort(m) {
        if (m.locked) return "锁";
        if (m.enabled && m.activeUserName) return "活";
        if (m.enabled) return "待";
        return "静";
    }
    function speakerStateOf(f) {
        let sp = f && f.speaker ? f.speaker : null;
        return {
            enabled: sp ? !!sp.enabled : true,
            channel: sp && sp.channel ? String(sp.channel) : "mono",
            gain: sp && isFinite(Number(sp.gain)) ? Number(sp.gain) : 1.0,
            maxDistance: sp && isFinite(Number(sp.maxDistance)) ? Number(sp.maxDistance) : speakerDefaultRange(f ? f.kind : ""),
            videoTarget: sp && sp.videoTarget ? String(sp.videoTarget) : ""
        };
    }
    function speakerDefaultRange(kind) {
        if (kind === "long_speaker") return 96;
        if (kind === "stack_speaker") return 72;
        if (kind === "speaker") return 28;
        return 64;
    }
    function speakerModelLabel(kind) {
        if (kind === "long_speaker") return "长阵音响";
        if (kind === "stack_speaker") return "落地线阵音响";
        if (kind === "speaker") return "音响";
        return "短阵音响";
    }
    function speakerChannelColor(ch) {
        if (ch === "left") return 0x38bdf8;
        if (ch === "right") return 0xf59e0b;
        return 0xf4f4f5;
    }
    function speakerChannelLabel(ch) {
        if (ch === "left") return "左声道";
        if (ch === "right") return "右声道";
        return "二合一单声道";
    }
    function speakerChannelShort(ch) {
        if (ch === "left") return "L";
        if (ch === "right") return "R";
        return "M";
    }
    function readVideoScreens() {
        try {
            let raw = String(monoHost.videoScreensJson() || "[]");
            let parsed = JSON.parse(raw);
            return Array.isArray(parsed) ? parsed : [];
        } catch (ignored) {
            return [];
        }
    }
    function videoScreensKeyOf(list) {
        return JSON.stringify(list.map(function (s) { return [s.key, !!s.playing, !!s.loaded, s.backend || ""]; }));
    }
    function isTypingTextField() {
        let uf = uiScene.getKeyboardFocus();
        let mf = mainScene.getKeyboardFocus();
        return (uf && (uf === speakerTargetField || uf === singleNameField || uf === singleGroupField || uf === groupInputField || uf === sceneNameField))
            || (mf && (mf === speakerTargetField || mf === singleNameField || mf === singleGroupField || mf === groupInputField || mf === sceneNameField));
    }
    function stageFixtures() {
        if (!state.stageId) return [];
        return state.fixtures.filter(function (f) { return f.stageId === state.stageId; });
    }
    function kindFixtures(kind) {
        if (!state.stageId) return [];
        let k = kind || state.kind;
        return state.fixtures.filter(function (f) { return matchesTabKind(f, k) && f.stageId === state.stageId; });
    }
    function stageScenes() {
        if (!state.stageId) return [];
        return state.scenes.filter(function (sc) { return sc.stageId === state.stageId; });
    }
    function controller(kind) {
        let k = kind || state.kind;
        if (state.stageId && state.stageControllers && state.stageControllers[state.stageId]) {
            let map = state.stageControllers[state.stageId];
            if (map[k]) return map[k];
        }
        return { groupDelay: 0, carouselEnabled: false, carouselTicks: 5, carouselMembers: [] };
    }
    function targetIds() {
        if (!hasBoundStage()) return [];
        let t = tab();
        if (t.selected.length > 0) return t.selected.slice();
        if (t.focusedId && fixture(t.focusedId) && fixture(t.focusedId).stageId === state.stageId) return [t.focusedId];
        return [];
    }
    function targetFixture() {
        let ids = targetIds();
        return ids.length ? fixture(ids[0]) : null;
    }
    function canEdit() { return connected() && hasBoundStage() && targetIds().length > 0; }
    function clearTabSelections() {
        KINDS.forEach(function (k) {
            let ts = tabStates[k.id];
            ts.selected = [];
            ts.focusedId = null;
        });
    }
    function bindConsoleStage(nextStageId) {
        let sid = nextStageId ? String(nextStageId) : "";
        if (sid === state.stageId) return;
        saveScrolls();
        releaseHoldStrobe();
        flush();
        state.stageId = sid;
        state.scenePage = 0;
        clearTabSelections();
        confirmation = null;
        rhythmOverride = null;
        followModeClearUntil = 0;
        lastFollowKey = "";
        lastFollowSelKey = "";
        if (!isRemote) monoHost.recordStageId(state.stageId);
        syncSharedView(true);
        rebuild = true;
    }

    function fixturePivotY(f) {
        if (f.mount === "ceiling") return Number(f.y) + 0.4722;
        if (f.mount === "wall") return Number(f.y) + 0.5;
        return Number(f.y) + 0.5278;
    }
    function nearbyPlayersForSelection() {
        let ids = targetIds();
        if (!ids.length || !state.players || !state.players.length) return [];
        let selected = [];
        for (let i = 0; i < ids.length; i++) {
            let f = fixture(ids[i]);
            if (f) selected.push(f);
        }
        if (!selected.length) return [];
        let out = [];
        for (let i = 0; i < state.players.length; i++) {
            let p = state.players[i];
            if (!p || !p.id) continue;
            let minDist = Infinity;
            for (let j = 0; j < selected.length; j++) {
                let f = selected[j];
                if (f.dimension !== p.dimension) continue;
                let dx = Number(p.x) - (Number(f.x) + 0.5);
                let dy = (Number(p.y) + 0.936) - fixturePivotY(f);
                let dz = Number(p.z) - (Number(f.z) + 0.5);
                let d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < minDist) minDist = d;
            }
            if (minDist <= 64.0) {
                out.push({ id: String(p.id), dist: minDist });
            }
        }
        out.sort(function (a, b) {
            if (a.dist !== b.dist) return a.dist - b.dist;
            return a.id < b.id ? -1 : (a.id > b.id ? 1 : 0);
        });
        return out;
    }
    function followSelectionStatus() {
        let ids = targetIds();
        if (!ids.length) return { target: "", anyTarget: false, suppressed: false, active: false, mixed: false };
        let firstTarget = "";
        let hasFirst = false;
        let anyTarget = false;
        let mixed = false;
        let anySuppressed = false;
        let anyActive = false;
        for (let i = 0; i < ids.length; i++) {
            let f = fixture(ids[i]);
            if (!f || !f.state) continue;
            let ft = f.state.followTarget ? String(f.state.followTarget) : "";
            if (ft) anyTarget = true;
            if (!hasFirst) {
                firstTarget = ft;
                hasFirst = true;
            } else if (ft.toLowerCase() !== firstTarget.toLowerCase()) {
                mixed = true;
            }
            if (f.followSuppressed) anySuppressed = true;
            if (f.followActive) anyActive = true;
        }
        return { target: firstTarget, anyTarget: anyTarget, suppressed: anySuppressed, active: anyActive, mixed: mixed };
    }
    function isFollowManualMode() {
        let selKey = targetIds().join(",");
        if (selKey !== lastFollowSelKey) {
            lastFollowSelKey = selKey;
            followModeClearUntil = 0;
        }
        let info = followSelectionStatus();
        if (!info.anyTarget && followModeClearUntil > 0) {
            followModeClearUntil = 0;
        }
        if (info.anyTarget && Date.now() > followModeClearUntil) return false;
        return followMode === "manual";
    }
    function followUiKey() {
        let nearby = nearbyPlayersForSelection();
        let ids = [];
        for (let i = 0; i < nearby.length; i++) ids.push(nearby[i].id);
        let info = followSelectionStatus();
        return ids.join(",") + "|" + info.target + "|" + (info.anyTarget ? 1 : 0) + "|" + (info.suppressed ? 1 : 0) + "|" + (info.mixed ? 1 : 0) + "|" + (isFollowManualMode() ? 1 : 0);
    }
    function syncFollowStatusDisplay() {
        if (state.kind !== "follow" || state.showConnection) return;
        let nearby = nearbyPlayersForSelection();
        let info = followSelectionStatus();
        if (followStatusLabel && followStatusDotBox) {
            let dotColor = 0x52525b;
            let textVal = "64 格内可选";
            let textCol = C.secondary;
            if (info.anyTarget) {
                if (!info.mixed && info.target) {
                    if (info.suppressed) {
                        dotColor = C.off;
                        textVal = "超距熄灭 · " + info.target;
                        textCol = C.offHex;
                    } else {
                        dotColor = C.ok;
                        textVal = "已锁定 · " + info.target;
                        textCol = C.ink;
                    }
                } else {
                    if (info.suppressed) {
                        dotColor = C.off;
                        textVal = "多目标 · 部分超距";
                        textCol = C.offHex;
                    } else {
                        dotColor = C.ok;
                        textVal = "已锁定 · 多个目标";
                        textCol = C.ink;
                    }
                }
            }
            followStatusDotBox.setBg(dotColor);
            followStatusLabel.setText(textVal);
            followStatusLabel.setColor(colorObj(textCol));
        }
        if (followCountLabel) {
            followCountLabel.setText(nearby.length > 0 ? (nearby.length + " 人在范围内") : "范围 64 格");
        }
        if (followDistLabels.length > 0) {
            let distById = Object.create(null);
            for (let i = 0; i < nearby.length; i++) {
                distById[nearby[i].id.toLowerCase()] = nearby[i].dist;
            }
            let matchTarget = (!info.mixed && info.target) ? info.target.toLowerCase() : "";
            for (let i = 0; i < followDistLabels.length; i++) {
                let row = followDistLabels[i];
                let key = row.id.toLowerCase();
                let d = distById[key];
                let distStr = d !== undefined ? (d.toFixed(1) + " 格") : "--";
                if (row.lastText !== distStr) {
                    row.lastText = distStr;
                    row.label.setText(distStr);
                }
                let act = !!matchTarget && matchTarget === key;
                if (row.lastActive !== act) {
                    row.lastActive = act;
                    row.label.setColor(colorObj(act ? C.darkInk : C.secondary));
                }
            }
        }
    }
    function buildFollowModeToggle(tx, ty) {
        button(body, "跟随玩家", tx, ty, 76, 22, function () {
            if (!isFollowManualMode()) return;
            followMode = "follow";
            followModeClearUntil = 0;
            rebuild = true;
        }, {
            bg: C.panel, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.secondary, activeText: C.darkInk, radius: 6, fontScale: 0.78,
            active: function () { return !isFollowManualMode(); },
            enabled: canEdit
        });
        button(body, "手动角度", tx + 80, ty, 76, 22, function () {
            let wasManual = isFollowManualMode();
            let hadTarget = followSelectionStatus().anyTarget;
            followMode = "manual";
            if (!wasManual || hadTarget) {
                followModeClearUntil = Date.now() + 1200;
                patch({ followTarget: "" }, true);
            }
            if (!wasManual) rebuild = true;
        }, {
            bg: C.panel, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.secondary, activeText: C.darkInk, radius: 6, fontScale: 0.78,
            active: function () { return isFollowManualMode(); },
            enabled: canEdit
        });
    }

    function send(op, data, label, autoBind) {
        if (!connected()) { notice("未连接", true); return; }
        let id = String(monoBridge.sendFor(instanceId, op, JSON.stringify(data)));
        if (!id) { notice("发送队列已满，稍后再试", true); return; }
        requests[id] = { label: label || "", at: Date.now(), autoBind: !!autoBind };
    }
    function flush() {
        if (pending) {
            let value = pending;
            pending = null;
            send("fixture.patch", { stageId: value.stageId || "", ids: value.ids, patch: value.patch }, "");
        }
        if (pendingSpeaker) {
            let value = pendingSpeaker;
            pendingSpeaker = null;
            send("speaker.patch", { stageId: value.stageId || "", ids: value.ids, patch: value.patch }, "");
        }
        if (pendingMic) {
            let value = pendingMic;
            pendingMic = null;
            send("mic.patch", { stageId: value.stageId || "", ids: value.ids, patch: value.patch }, "");
        }
        flushCtrl();
    }
    function flushCtrl() {
        if (pendingDelay) {
            let d = pendingDelay;
            pendingDelay = null;
            send("controller.groupDelay", d, "");
        }
        pendingCtrlAt = 0;
    }
    function queueGroupDelay(kind, ticks) {
        if (!canEditStage() || kind === "speaker" || kind === "mic") return;
        pendingDelay = { stageId: state.stageId, kind: kind, ticks: Math.round(ticks) };
        if (!pendingCtrlAt) pendingCtrlAt = Date.now();
    }
    function patch(changes, immediate) {
        if (refreshing || !canEdit()) return;
        if (state.serverVersion < 3) {
            notice("服务端插件版本过旧，请更新插件并重启", true);
            return;
        }
        let ids = targetIds();
        if (!ids.length) return;
        if (pending && (pending.ids.join(",") !== ids.join(",") || pending.stageId !== state.stageId)) flush();
        if (!pending) pending = { stageId: state.stageId, ids: ids, patch: {} };
        Object.keys(changes).forEach(function (key) {
            if (key === "effect") {
                if (!pending.patch.effect) pending.patch.effect = {};
                Object.keys(changes.effect).forEach(function (ek) {
                    let ev = changes.effect[ek];
                    if (typeof ev === "number" && !isFinite(ev)) return;
                    pending.patch.effect[ek] = ev;
                });
            } else {
                let v = changes[key];
                if (typeof v === "number" && !isFinite(v)) return;
                pending.patch[key] = v;
            }
        });
        if (!pendingAt) pendingAt = Date.now();
        if (immediate) { flush(); pendingAt = 0; }
    }

    function patchSpeaker(changes, immediate) {
        if (refreshing || !canEdit()) return;
        let ids = targetIds();
        if (!ids.length) return;
        if (pendingSpeaker && (pendingSpeaker.ids.join(",") !== ids.join(",") || pendingSpeaker.stageId !== state.stageId)) flush();
        if (!pendingSpeaker) pendingSpeaker = { stageId: state.stageId, ids: ids, patch: {} };
        Object.keys(changes).forEach(function (key) {
            let v = changes[key];
            if (typeof v === "number" && !isFinite(v)) return;
            pendingSpeaker.patch[key] = v;
        });
        if (!pendingAt) pendingAt = Date.now();
        if (immediate) { flush(); pendingAt = 0; }
    }

    function patchMic(changes, immediate) {
        if (refreshing || !canEdit()) return;
        let ids = targetIds();
        if (!ids.length) return;
        if (pendingMic && (pendingMic.ids.join(",") !== ids.join(",") || pendingMic.stageId !== state.stageId)) flush();
        if (!pendingMic) pendingMic = { stageId: state.stageId, ids: ids, patch: {} };
        Object.keys(changes).forEach(function (key) {
            let v = changes[key];
            if (typeof v === "number" && !isFinite(v)) return;
            pendingMic.patch[key] = v;
        });
        if (!pendingAt) pendingAt = Date.now();
        if (immediate) { flush(); pendingAt = 0; }
    }

    function releaseHoldStrobe() {
        if (!heldStrobe) return;
        let ids = heldStrobe.ids;
        let sid = heldStrobe.stageId || state.stageId || "";
        heldStrobe = null;
        syncButtons();
        if (connected()) send("fixture.holdStrobe", { stageId: sid, ids: ids, on: false }, "");
    }
    function startHoldStrobe(ids) {
        releaseHoldStrobe();
        if (!canEditStage() || !ids.length) return;
        heldStrobe = { stageId: state.stageId, ids: ids.slice() };
        syncButtons();
        send("fixture.holdStrobe", { stageId: state.stageId, ids: heldStrobe.ids, on: true }, "");
    }
    function switchKind(kind) {
        if (state.kind === kind && !state.showConnection) return;
        saveScrolls();
        releaseHoldStrobe();
        flush();
        state.kind = kind;
        state.showConnection = false;
        confirmation = null;
        rhythmOverride = null;
        followModeClearUntil = 0;
        lastFollowKey = "";
        lastFollowSelKey = "";
        rebuild = true;
    }
    function saveScrolls() {
        if (listScrollPane && listScrollKind && tabStates[listScrollKind]) {
            tabStates[listScrollKind].listScroll = Number(listScrollPane.getScrollY());
        }
        if (followScrollPane && tabStates.follow) {
            tabStates.follow.followScroll = Number(followScrollPane.getScrollY());
        }
        if (stageScrollPane) {
            state.stageScroll = Number(stageScrollPane.getScrollY());
        }
    }
    function confirmed(key, action, prompt) {
        if (confirmation === key && Date.now() < confirmationAt) { confirmation = null; action(); }
        else { confirmation = key; confirmationAt = Date.now() + 4000; notice(prompt || "再次点击确认删除", true); }
    }

    function rgbToHex(r, g, b) {
        function h(n) { let s = Math.max(0, Math.min(255, Math.round(n))).toString(16); return s.length < 2 ? "0" + s : s; }
        return "#" + h(r) + h(g) + h(b);
    }
    function hsvToRgb(h, s, v) {
        h = ((h % 360) + 360) % 360 / 60;
        let c = v * s, x = c * (1 - Math.abs((h % 2) - 1));
        let r = 0, g = 0, b = 0;
        if (h < 1) { r = c; g = x; }
        else if (h < 2) { r = x; g = c; }
        else if (h < 3) { g = c; b = x; }
        else if (h < 4) { g = x; b = c; }
        else if (h < 5) { r = x; b = c; }
        else { r = c; b = x; }
        let m = v - c;
        return [Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255)];
    }
    function rgbToHsv(r, g, b) {
        r /= 255; g /= 255; b /= 255;
        let mx = Math.max(r, g, b), mn = Math.min(r, g, b), d = mx - mn, h = 0;
        if (d > 1e-6) {
            if (mx === r) h = ((g - b) / d) % 6;
            else if (mx === g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h *= 60;
            if (h < 0) h += 360;
        }
        return [h, mx === 0 ? 0 : d / mx, mx];
    }

    let SLIDER_STYLE = new Slider.SliderStyle();
    SLIDER_STYLE.background = D_TRACK_BG;
    SLIDER_STYLE.knobBefore = D_TRACK_FILL;
    SLIDER_STYLE.knob = D_KNOB;

    function sanitizeNumber(v, min, max, isInt) {
        if (!isFinite(v)) return min;
        let clamped = Math.max(min, Math.min(max, v));
        return isInt ? Math.round(clamped) : Math.round(clamped * 10000) / 10000;
    }

    function makeSlider(parent, title, key, min, max, step, x, y, width, format, onChange) {
        text(parent, title, x, y + 18, width - 76, 16, 0.80, C.secondary);
        let valLabel = text(parent, "--", x + width - 76, y + 18, 76, 16, 0.82, C.ink, Align.right);
        let el = add(parent, new Slider(min, max, step, false, SLIDER_STYLE), x, y, width, 18);
        el.setRound(false);
        let isInt = !!INT_KEYS[key];
        el.changed(run(function () {
            if (refreshing) return;
            let raw = Number(el.getValue());
            if (!isFinite(raw)) return;
            let v = sanitizeNumber(raw, min, max, isInt);
            valLabel.setText(format(v));
            if (onChange) { onChange(v); return; }
            let change = {};
            if (key.indexOf("effect.") === 0) { change.effect = {}; change.effect[key.substring(7)] = v; }
            else change[key] = v;
            patch(change, false);
        }));
        if (key) controls.push({ element: el, label: valLabel, key: key, format: format, min: min, max: max });
        return { element: el, label: valLabel };
    }

    function makeSeg(parent, items, x, y, width, height, getVal, onSelect) {
        let count = items.length;
        let gap = 4;
        let w = Math.floor((width - (count - 1) * gap) / count);
        items.forEach(function (it, idx) {
            let bx = x + idx * (w + gap);
            let bw = idx === count - 1 ? width - idx * (w + gap) : w;
            button(parent, it[0], bx, y, bw, height, function () { onSelect(it[1]); }, {
                bg: C.panel, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                textColor: C.secondary, activeText: C.darkInk, radius: 6, fontScale: 0.82,
                active: function () { return getVal() === it[1]; },
                enabled: canEdit
            });
        });
    }

    function makeColorWheel(parent, x, y, width, height) {
        let wheel = { h: 0, s: 0, v: 1, dragging: false, lastKey: "" };
        let hTotal = height || 280;
        boxSurface(parent, x, y, width, hTotal, D_WELL);
        let pad = 10, swH = 26, hueH = 22;
        let svW = width - pad * 2;
        let hueY = y + pad + swH + 8;
        let svY = hueY + hueH + 8;
        let svH = Math.max(80, hTotal - (svY - y) - pad);
        wheel.svDraw = D.svWheel();
        wheel.hueDraw = D.hueStrip();
        let svImg = add(parent, new Image(wheel.svDraw), x + pad, svY, svW, svH);
        svImg.setScaling(Packages.arc.util.Scaling.stretch);
        svImg.touchable = Touchable.enabled;
        let hueImg = add(parent, new Image(wheel.hueDraw), x + pad, hueY, svW, hueH);
        hueImg.setScaling(Packages.arc.util.Scaling.stretch);
        hueImg.touchable = Touchable.enabled;

        let swBox = D.box(0xffffff, C.hairline, 1, 6);
        boxSurface(parent, x + pad, y + pad, swH, swH, swBox);
        wheel.swatchBox = swBox;
        let hexField = field(parent, "#ffffff", "#RRGGBB", x + pad + swH + 8, y + pad, width - pad * 2 - swH - 76, swH, 7);
        wheel.hexField = hexField;
        button(parent, "应用", x + width - pad - 60, y + pad, 60, swH, function () {
            let raw = String(hexField.getText()).trim().replace(/^#/, "");
            if (!/^[0-9a-f]{6}$/i.test(raw)) { notice("请输入 6 位色号，如 FFFFFF", true); return; }
            let n = parseInt(raw, 16);
            wheel.setColor(n);
            patch({ color: n }, true);
        }, { bg: C.raised, activeBg: C.white, radius: 6, fontScale: 0.80, enabled: canEdit });

        wheel.paint = function () {
            let key = wheel.h.toFixed(1) + "," + wheel.s.toFixed(3) + "," + wheel.v.toFixed(3);
            if (key === wheel.lastKey) return;
            wheel.lastKey = key;
            wheel.svDraw.setHsv(wheel.h / 360, wheel.s, wheel.v);
            wheel.hueDraw.setHue(wheel.h / 360);
            let rgb = hsvToRgb(wheel.h, wheel.s, wheel.v);
            wheel.swatchBox.setBg((rgb[0] << 16) | (rgb[1] << 8) | rgb[2]);
            let hex = rgbToHex(rgb[0], rgb[1], rgb[2]);
            if (uiScene.getKeyboardFocus() !== hexField && mainScene.getKeyboardFocus() !== hexField) {
                hexField.setText(hex);
            }
        };
        wheel.setColor = function (intColor) {
            if (!isFinite(intColor)) intColor = 0xffffff;
            let hsv = rgbToHsv((intColor >> 16) & 255, (intColor >> 8) & 255, intColor & 255);
            if (hsv[1] > 1e-4) wheel.h = hsv[0];
            wheel.s = hsv[1];
            wheel.v = hsv[2];
            wheel.paint();
        };
        function emitColor() {
            wheel.paint();
            let rgb = hsvToRgb(wheel.h, wheel.s, wheel.v);
            let intCol = (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
            patch({ color: intCol }, false);
        }
        function pickSV(px, py) {
            wheel.s = Math.max(0, Math.min(1, px / svW));
            wheel.v = Math.max(0, Math.min(1, py / svH));
            emitColor();
        }
        function pickHue(px) {
            wheel.h = Math.max(0, Math.min(359.9, (px / svW) * 360));
            emitColor();
        }
        svImg.addListener(new JavaAdapter(InputListener, {
            touchDown: function (ev, px, py) { if (!canEdit()) return false; ev.stop(); wheel.dragging = true; pickSV(px, py); return true; },
            touchDragged: function (ev, px, py) { if (wheel.dragging) pickSV(px, py); },
            touchUp: function () { wheel.dragging = false; flush(); }
        }));
        hueImg.addListener(new JavaAdapter(InputListener, {
            touchDown: function (ev, px) { if (!canEdit()) return false; ev.stop(); wheel.dragging = true; pickHue(px); return true; },
            touchDragged: function (ev, px) { if (wheel.dragging) pickHue(px); },
            touchUp: function () { wheel.dragging = false; flush(); }
        }));
        wheel.paint();
        colorWheels.push(wheel);
        return wheel;
    }

    function makeHoldStrobeButton(parent, x, y, width, height, idsFn) {
        let btn = button(parent, "按住频闪", x, y, width, height, null, {
            bg: C.raised, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.80,
            active: function () { return !!heldStrobe; },
            enabled: canEdit
        });
        btn.addListener(new JavaAdapter(InputListener, {
            touchDown: function (ev) { if (!canEdit()) return false; ev.stop(); startHoldStrobe(idsFn()); return true; },
            touchUp: function () { releaseHoldStrobe(); },
            exit: function (ev, px, py, pointer) { if (pointer === 0) releaseHoldStrobe(); }
        }));
        return btn;
    }

    function readControlValue(st, key, f) {
        let raw;
        if (key === "speaker.gainPct") {
            let sp = speakerStateOf(f);
            raw = Math.round(sp.gain * 100);
        } else if (key === "speaker.maxDistance") {
            let sp = speakerStateOf(f);
            raw = Math.round(sp.maxDistance);
        } else if (key === "mic.gainPct") {
            let m = micStateOf(f);
            raw = Math.round(m.gain * 100);
        } else if (key === "alpha") raw = isFinite(st.intensity) ? Math.round(st.intensity * 255) : DEFAULTS.alpha;
        else if (key.indexOf("effect.") === 0) raw = st.effect ? st.effect[key.substring(7)] : undefined;
        else raw = st[key];
        let num = Number(raw);
        if (raw === undefined || raw === null || !isFinite(num)) {
            return DEFAULTS[key] !== undefined ? DEFAULTS[key] : 0;
        }
        return num;
    }

    function lightModeOf(f) {
        if (!f || !f.state || !f.state.effect) return "STEADY";
        if (f.state.effect.strobe) return "STROBE";
        if (f.state.effect.flow) return "FLOW";
        if (f.state.effect.breathe) return "BREATHE";
        return "STEADY";
    }
    function activeRhythmMode() {
        let actual = lightModeOf(targetFixture());
        if (rhythmOverride) {
            let idsKey = targetIds().join(",");
            if (rhythmOverride.idsKey !== idsKey || Date.now() > rhythmOverride.until || actual === rhythmOverride.mode) {
                rhythmOverride = null;
            } else {
                return rhythmOverride.mode;
            }
        }
        return actual;
    }
    function makeModePane(parent) {
        let pane = D.batchGroup();
        pane.touchable = Touchable.childrenOnly;
        return add(parent, pane, 0, 0, WIDTH, 780);
    }
    function syncRhythmPanes(mode) {
        if (!rhythmPanes) return;
        let active = mode || "STEADY";
        ["STEADY", "BREATHE", "FLOW", "STROBE"].forEach(function (key) {
            let p = rhythmPanes[key];
            if (!p) return;
            let show = key === active;
            p.visible = show;
            p.touchable = show ? Touchable.childrenOnly : Touchable.disabled;
        });
    }

    function refreshControls() {
        let f = targetFixture();
        let st = f ? f.state : null;
        let ctrl = controller();
        refreshing = true;
        syncRhythmPanes(activeRhythmMode());
        if (delaySlider) {
            let nonLight = state.kind === "speaker" || state.kind === "mic";
            delaySlider.setDisabled(!canEditStage() || nonLight);
            if (!delaySlider.isDragging() && !pendingDelay) {
                let dVal = canEditStage() && !nonLight && isFinite(ctrl.groupDelay) ? ctrl.groupDelay : 0;
                delaySlider.setValue(dVal, false);
                delayOut.setText(dVal + " tick");
            }
        }
        for (let i = 0; i < controls.length; i++) {
            let c = controls[i];
            let isAudioKey = c.key.indexOf("speaker.") === 0 || c.key.indexOf("mic.") === 0;
            c.element.setDisabled(!canEdit() || (!st && !isAudioKey) || !f);
            if (!f || (!st && !isAudioKey)) { c.label.setText("--"); continue; }
            if (c.element.isDragging() || pending || pendingSpeaker || pendingMic) continue;
            let v = Math.max(c.min, Math.min(c.max, readControlValue(st, c.key, f)));
            c.element.setValue(v, false);
            c.label.setText(c.format(v));
        }
        for (let i = 0; i < colorWheels.length; i++) {
            let w = colorWheels[i];
            if (st && !w.dragging && !pending) w.setColor(st.color);
        }
        for (let i = 0; i < swatches.length; i++) {
            let sw = swatches[i];
            let item = fixture(sw.id);
            if (!item) continue;
            if (isSpeakerKind(item.kind)) {
                let sp = speakerStateOf(item);
                let col = sp.enabled ? speakerChannelColor(sp.channel) : 0x2c2c32;
                let tag = sp.enabled ? speakerChannelShort(sp.channel) : "静";
                if (sw.lastCol !== col) {
                    sw.lastCol = col;
                    sw.box.setBg(col);
                }
                if (sw.lastTag !== tag || sw.lastOn !== sp.enabled) {
                    sw.lastTag = tag;
                    sw.lastOn = sp.enabled;
                    sw.stateLabel.setText(tag);
                    sw.stateLabel.setColor(colorObj(sp.enabled ? C.ink : C.muted));
                }
                continue;
            }
            if (isMicKind(item.kind)) {
                let m = micStateOf(item);
                let col = micStatusColor(m);
                let tag = micStatusShort(m);
                let isActive = !m.locked && m.enabled;
                if (sw.lastCol !== col) {
                    sw.lastCol = col;
                    sw.box.setBg(col);
                }
                if (sw.lastTag !== tag || sw.lastOn !== isActive) {
                    sw.lastTag = tag;
                    sw.lastOn = isActive;
                    sw.stateLabel.setText(tag);
                    sw.stateLabel.setColor(colorObj(m.locked ? C.offHex : (isActive ? C.ink : C.muted)));
                }
                continue;
            }
            let col = item.state.enabled ? (item.state.color & 0xffffff) : 0x2c2c32;
            if (sw.lastCol !== col) {
                sw.lastCol = col;
                sw.box.setBg(col);
            }
            if (sw.lastOn !== item.state.enabled) {
                sw.lastOn = item.state.enabled;
                sw.stateLabel.setText(item.state.enabled ? "开" : "关");
                sw.stateLabel.setColor(colorObj(item.state.enabled ? C.ink : C.muted));
            }
        }
        syncFollowStatusDisplay();
        refreshing = false;
        syncButtons();
    }

    function buildConsole() {
        boxSurface(body, 16, 732, WIDTH - 32, 40, D_PANEL);
        let tabX = 24;
        KINDS.forEach(function (k) {
            let count = kindFixtures(k.id).length;
            let w = 132;
            button(body, k.label + "  " + count, tabX, 736, w, 32, function () { switchKind(k.id); }, {
                bg: C.panel, activeBg: C.white, border: C.panel, activeBorder: C.whiteBorder,
                textColor: C.secondary, activeText: C.darkInk, radius: 8, fontScale: 0.84, highlight: false,
                active: function () { return !state.showConnection && state.kind === k.id; }
            });
            tabX += w + 6;
        });
        let boundStage = currentStage();
        let stageChipLabel = boundStage ? ("舞台 · " + boundStage.name) : "未绑定舞台 · 去绑定";
        button(body, stageChipLabel, 1044, 736, 252, 32, function () {
            saveScrolls();
            state.showConnection = true;
            rebuild = true;
        }, {
            bg: boundStage ? C.raised : C.card,
            activeBg: C.white,
            border: boundStage ? C.strongBorder : C.off,
            activeBorder: C.whiteBorder,
            textColor: boundStage ? C.ink : C.secondary,
            activeText: C.darkInk,
            radius: 8,
            fontScale: 0.82
        });

        let scenesList = stageScenes();
        boxSurface(body, 16, 684, WIDTH - 32, 40, D_PANEL);
        sceneNameField = field(body, "", "场景名称", 24, 688, 176, 32, 32);
        button(body, "保存场景", 208, 688, 92, 32, function () {
            if (!canEditStage()) { notice("请先在连接页绑定舞台", true); return; }
            let name = String(sceneNameField.getText()).trim();
            if (!name) { notice("请输入场景名称", true); return; }
            send("scene.save", { stageId: state.stageId, name: name }, "已保存场景");
            sceneNameField.setText("");
        }, { bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.84, primary: true, enabled: canEditStage });
        button(body, "重置本类", 308, 688, 88, 32, function () {
            if (!canEditStage() || state.kind === "speaker" || state.kind === "mic") return;
            releaseHoldStrobe();
            flush();
            send("controller.resetType", { stageId: state.stageId, kind: state.kind }, "已重置");
        }, { bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 8, fontScale: 0.82, enabled: function () { return canEditStage() && state.kind !== "speaker" && state.kind !== "mic"; } });

        let perScenePage = 4;
        let scenePages = Math.max(1, Math.ceil(scenesList.length / perScenePage));
        state.scenePage = Math.min(state.scenePage, scenePages - 1);
        if (scenesList.length > perScenePage) {
            button(body, "<", 408, 688, 28, 32, function () { state.scenePage--; rebuild = true; }, {
                bg: C.raised, radius: 6, fontScale: 0.84, enabled: function () { return state.scenePage > 0; }
            });
            button(body, ">", 1268, 688, 28, 32, function () { state.scenePage++; rebuild = true; }, {
                bg: C.raised, radius: 6, fontScale: 0.84, enabled: function () { return state.scenePage + 1 < scenePages; }
            });
        }
        let sx = scenesList.length > perScenePage ? 444 : 412;
        let slice = scenesList.slice(state.scenePage * perScenePage, state.scenePage * perScenePage + perScenePage);
        slice.forEach(function (sc) {
            let cw = 200;
            boxSurface(body, sx, 688, cw, 32, D_CHIP);
            text(body, sc.name, sx + 10, 694, 102, 20, 0.82, C.ink);
            button(body, "加载", sx + 114, 692, 44, 24, function () {
                send("scene.apply", { stageId: state.stageId, id: sc.id }, "已加载 " + sc.name);
            }, { bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 5, fontScale: 0.78, primary: true, enabled: canEditStage });
            button(body, "删", sx + 162, 692, 32, 24, function () {
                confirmed("scene:" + sc.id, function () { send("scene.delete", { stageId: state.stageId, id: sc.id }, "已删除场景"); });
            }, { bg: C.card, activeBg: C.off, border: C.hairline, hoverBorder: C.off, textColor: C.muted, activeText: C.ink, radius: 5, fontScale: 0.78, enabled: canEditStage });
            sx += cw + 8;
        });

        if (state.showConnection) {
            buildConnectionView();
            return;
        }
        buildSidebar();
        buildRightPanel();
    }

    function buildSidebar() {
        let t = tab();
        let list = kindFixtures();
        boxSurface(body, 16, 36, 296, 640, D_PANEL);
        let allSelected = list.length > 0 && t.selected.length === list.length;
        button(body, allSelected ? "取消全选" : "全选本类", 28, 632, 204, 32, function () {
            saveScrolls();
            if (allSelected) t.selected = [];
            else t.selected = list.map(function (f) { return f.id; });
            t.focusedId = null;
            rebuild = true;
        }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.84,
            active: function () { return allSelected; },
            enabled: canEditStage
        });
        let unitLabel = state.kind === "speaker" ? " 台" : (state.kind === "mic" ? " 支" : " 盏");
        text(body, list.length + unitLabel, 240, 636, 60, 24, 0.82, C.muted, Align.right);

        let groupsMap = {};
        let groupNames = [];
        let ungrouped = [];
        list.forEach(function (f) {
            let g = f.group || "";
            if (!g) { ungrouped.push(f); return; }
            if (!groupsMap[g]) { groupsMap[g] = []; groupNames.push(g); }
            groupsMap[g].push(f);
        });
        groupNames.sort();

        let rows = [];
        groupNames.forEach(function (gName) {
            let members = groupsMap[gName];
            let collapsed = !!t.collapsed[gName];
            rows.push({ type: "group", name: gName, members: members, collapsed: collapsed, h: 36 });
            if (!collapsed) {
                members.forEach(function (m) { rows.push({ type: "item", fixture: m, h: 36 }); });
            }
        });
        ungrouped.forEach(function (f) { rows.push({ type: "item", fixture: f, h: 36 }); });

        let totalH = 12;
        rows.forEach(function (r) { totalH += r.h; });
        let sb = scrollBox(body, 24, 44, 280, 580, totalH);
        listScrollPane = sb.pane;
        listScrollKind = state.kind;
        let curY = sb.height - 6;

        if (!rows.length) {
            if (connected()) {
                let emptyLabel = state.kind === "speaker" ? "暂无音响" : (state.kind === "mic" ? "暂无麦克风" : "暂无灯具");
                text(sb.inner, hasBoundStage() ? emptyLabel : "未绑定舞台", 12, sb.height - 44, 244, 24, 0.86, C.muted);
            }
        } else {
            rows.forEach(function (r) {
                curY -= r.h;
                if (r.type === "group") {
                    let allIn = r.members.length > 0 && r.members.every(function (m) { return t.selected.indexOf(m.id) >= 0; });
                    button(sb.inner, r.collapsed ? ">" : "v", 2, curY + 4, 28, 28, function () {
                        saveScrolls();
                        t.collapsed[r.name] = !t.collapsed[r.name];
                        rebuild = true;
                    }, { bg: C.card, activeBg: C.card, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.80 });
                    button(sb.inner, r.name + "  " + r.members.length, 34, curY + 4, 232, 28, function () {
                        saveScrolls();
                        let everyIn = r.members.every(function (m) { return t.selected.indexOf(m.id) >= 0; });
                        if (everyIn) {
                            t.selected = t.selected.filter(function (id) { return !r.members.some(function (m) { return m.id === id; }); });
                        } else {
                            r.members.forEach(function (m) { if (t.selected.indexOf(m.id) < 0) t.selected.push(m.id); });
                        }
                        t.focusedId = null;
                        rebuild = true;
                    }, {
                        bg: C.card, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                        textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.82, align: Align.left,
                        active: function () { return allIn; }
                    });
                } else {
                    let f = r.fixture;
                    let checked = t.selected.indexOf(f.id) >= 0;
                    let focused = t.selected.length === 0 && t.focusedId === f.id;
                    button(sb.inner, "", 2, curY + 6, 24, 24, function () {
                        saveScrolls();
                        let idx = t.selected.indexOf(f.id);
                        if (idx < 0) t.selected.push(f.id); else t.selected.splice(idx, 1);
                        t.focusedId = null;
                        rebuild = true;
                    }, {
                        bg: C.well, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
                        textColor: C.ink, activeText: C.darkInk, radius: 5, fontScale: 0.80, highlight: false, checkmark: true,
                        active: function () { return checked; }
                    });
                    let isSp = isSpeakerKind(f.kind);
                    let isMc = isMicKind(f.kind);
                    let sp = isSp ? speakerStateOf(f) : null;
                    let mc = isMc ? micStateOf(f) : null;
                    let initCol = isSp ? (sp.enabled ? speakerChannelColor(sp.channel) : 0x2c2c32)
                        : (isMc ? micStatusColor(mc) : (f.state.enabled ? (f.state.color & 0xffffff) : 0x2c2c32));
                    let swBox = D.box(initCol, C.hairline, 1, 4);
                    boxSurface(sb.inner, 32, curY + 12, 12, 12, swBox);
                    button(sb.inner, f.name, 50, curY + 4, 184, 28, function () {
                        saveScrolls();
                        t.selected = [];
                        t.focusedId = f.id;
                        rebuild = true;
                    }, {
                        bg: C.panel, activeBg: C.raised,
                        border: C.panel, activeBorder: C.white,
                        textColor: C.secondary, activeText: C.ink, radius: 6, fontScale: 0.82, align: Align.left, highlight: false,
                        active: function () { return focused; }
                    });
                    let initOn = isSp ? sp.enabled : (isMc ? (!mc.locked && mc.enabled) : f.state.enabled);
                    let initTag = isSp ? (sp.enabled ? speakerChannelShort(sp.channel) : "静")
                        : (isMc ? micStatusShort(mc) : (f.state.enabled ? "开" : "关"));
                    let stLab = text(sb.inner, initTag, 238, curY + 8, 28, 20, 0.76, (isMc && mc.locked) ? C.offHex : (initOn ? C.ink : C.muted), Align.right);
                    swatches.push({ id: f.id, box: swBox, stateLabel: stLab, lastCol: initCol, lastOn: initOn, lastTag: initTag });
                }
            });
        }
        sb.pane.validate();
        sb.pane.setScrollY(t.listScroll || 0);
        sb.pane.updateVisualScroll();
    }

    function buildRightPanel() {
        let t = tab();
        boxSurface(body, 324, 36, 980, 640, D_PANEL);
        let batchMode = t.selected.length > 0;
        let singleFixture = !batchMode && t.focusedId ? fixture(t.focusedId) : null;
        if (!batchMode && !singleFixture) {
            if (!connected()) {
                let stText = lastStatus === "connecting" ? "连接中..."
                    : (lastStatus === "authenticating" ? "密钥验证中..."
                    : (lastStatus === "auth_required" ? "需要输入访问密钥"
                    : (lastStatus === "auth_failed" ? "访问密钥错误" : "未连接")));
                text(body, stText, 360, 384, 908, 28, 1.0, lastStatus === "auth_failed" ? C.offHex : C.secondary, Align.center);
                if (lastStatus !== "connecting" && lastStatus !== "authenticating") {
                    if (lastStatus === "auth_required" || lastStatus === "auth_failed") {
                        button(body, "前往输入密钥", 726, 326, 176, 36, function () { state.showConnection = true; rebuild = true; }, {
                            bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.88, primary: true
                        });
                    } else {
                        button(body, "重连", 688, 326, 112, 36, function () { autoConnect(true); }, {
                            bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.88, primary: true
                        });
                        button(body, "连接设置", 812, 326, 128, 36, function () { state.showConnection = true; rebuild = true; }, {
                            bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.88
                        });
                    }
                }
            } else if (!hasBoundStage()) {
                text(body, "当前控台未绑定舞台", 360, 396, 908, 28, 1.04, C.ink, Align.center);
                text(body, "在连接页创建或绑定舞台后，使用绑定工具右键灯具即可接入", 360, 360, 908, 24, 0.86, C.secondary, Align.center);
                button(body, "前往连接页绑定", 726, 302, 176, 38, function () { state.showConnection = true; rebuild = true; }, {
                    bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.88, primary: true
                });
            } else if (state.kind === "mic") {
                text(body, "舞台麦克风控制", 360, 412, 908, 28, 1.0, C.ink, Align.center);
                text(body, "选择左侧麦克风进行调音，或直接向当前舞台发放手持无线麦克风", 360, 376, 908, 24, 0.84, C.secondary, Align.center);
                button(body, "给自己发放舞台无线麦", 714, 316, 200, 38, function () {
                    send("mic.giveHandheld", { stageId: state.stageId, player: String(monoHost.playerName()) }, "");
                }, {
                    bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.86, primary: true, enabled: canEditStage
                });
            } else if (stageFixtures().length === 0) {
                text(body, "当前舞台暂无灯具", 360, 392, 908, 28, 1.0, C.ink, Align.center);
                text(body, "在连接页点击舞台旁的「绑定工具」，手持工具右键世界中的灯具接入", 360, 356, 908, 24, 0.84, C.secondary, Align.center);
                button(body, "去领取绑定工具", 734, 298, 160, 36, function () { state.showConnection = true; rebuild = true; }, {
                    bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.86
                });
            } else {
                text(body, "选左侧灯具控制", 360, 368, 908, 28, 0.96, C.muted, Align.center);
            }
            return;
        }

        let current = batchMode ? fixture(t.selected[0]) : singleFixture;
        if (!current) return;
        let ids = targetIds();

        if (state.kind === "speaker") {
            buildSpeakerRightPanel(current, ids, batchMode);
            return;
        }
        if (state.kind === "mic") {
            buildMicRightPanel(current, ids, batchMode);
            return;
        }

        if (batchMode) {
            text(body, "已选 " + ids.length + " 盏", 336, 636, 104, 24, 0.96, C.ink);
            button(body, "开启", 448, 632, 60, 32, function () { patch({ enabled: true, instant: true }, true); }, {
                bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.84, primary: true, enabled: canEdit
            });
            button(body, "关闭", 514, 632, 60, 32, function () { patch({ enabled: false, instant: true }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, radius: 8, fontScale: 0.84, enabled: canEdit
            });
            button(body, "渐变开启", 584, 632, 96, 32, function () { patch({ enabled: true, instant: false }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 8, fontScale: 0.82, enabled: canEdit
            });
            button(body, "渐变关闭", 686, 632, 96, 32, function () { patch({ enabled: false, instant: false }, true); }, {
                bg: C.card, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 8, fontScale: 0.82, enabled: canEdit
            });
            text(body, "分组", 804, 636, 36, 24, 0.82, C.secondary);
            groupInputField = field(body, current.group || "", "组名，留空移出", 844, 632, 176, 32, 32);
            button(body, "应用", 1028, 632, 64, 32, function () {
                send("fixture.setGroup", { stageId: state.stageId, ids: ids, group: String(groupInputField.getText()).trim() }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 8, fontScale: 0.82, enabled: canEdit });
        } else {
            singleNameField = field(body, current.name, "灯具名称", 336, 632, 176, 32, 64);
            button(body, "改名", 518, 632, 52, 32, function () {
                let n = String(singleNameField.getText()).trim();
                if (n) send("fixture.rename", { stageId: state.stageId, id: current.id, name: n }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82, enabled: canEdit });
            text(body, "分组", 582, 636, 34, 24, 0.82, C.secondary);
            singleGroupField = field(body, current.group || "", "组名", 620, 632, 128, 32, 32);
            button(body, "应用", 754, 632, 52, 32, function () {
                send("fixture.setGroup", { stageId: state.stageId, ids: [current.id], group: String(singleGroupField.getText()).trim() }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82, enabled: canEdit });
            text(body, "(" + current.x + ", " + current.y + ", " + current.z + ")", 814, 636, 132, 24, 0.78, C.muted, Align.right);
            button(body, "开启", 954, 632, 60, 32, function () { patch({ enabled: true, instant: true }, true); }, {
                bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.84, primary: true, enabled: canEdit
            });
            button(body, "关闭", 1020, 632, 60, 32, function () { patch({ enabled: false, instant: true }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, radius: 8, fontScale: 0.84, enabled: canEdit
            });
            button(body, "渐变开启", 1090, 632, 96, 32, function () { patch({ enabled: true, instant: false }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 8, fontScale: 0.82, enabled: canEdit
            });
            button(body, "渐变关闭", 1192, 632, 96, 32, function () { patch({ enabled: false, instant: false }, true); }, {
                bg: C.card, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 8, fontScale: 0.82, enabled: canEdit
            });
        }

        let isBeam = hasBeam(state.kind);
        let isLaser = state.kind === "laser";
        let lx = 336, rx = 820, cw = 472;
        let degFmt = function (v) { return v.toFixed(0) + "°"; };
        let lenFmt = function (v) { return v.toFixed(1) + " 格"; };
        let secFmt = function (v) { return v.toFixed(1) + " s"; };
        let flowSpdFmt = function (v) { return v.toFixed(1) + " 盏/秒"; };
        let flowWidFmt = function (v) { return v.toFixed(2) + " 盏"; };
        let tickFmt = function (v) { return Math.round(v) + " tick"; };
        let dec1 = function (v) { return v.toFixed(1); };
        let dec2 = function (v) { return v.toFixed(2); };
        let dec3 = function (v) { return v.toFixed(3); };
        let intFmt = function (v) { return String(Math.round(v)); };

        let cardTop = 620;
        if (isBeam) {
            let mH = 252, mY = cardTop - mH;
            let isFollow = state.kind === "follow";
            let followManual = isFollow && isFollowManualMode();
            boxSurface(body, lx, mY, cw, mH, D_CARD);
            if (isFollow && !followManual) {
                text(body, "玩家跟随", lx + 16, mY + mH - 28, 72, 20, 0.90, C.ink);
                buildFollowModeToggle(lx + 92, mY + mH - 30);
                button(body, "解除跟随", lx + cw - 88, mY + mH - 30, 72, 22, function () {
                    followModeClearUntil = 0;
                    patch({ followTarget: "" }, true);
                }, {
                    bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.78,
                    enabled: function () { return canEdit() && followSelectionStatus().anyTarget; }
                });

                boxSurface(body, lx + 16, mY + 190, cw - 32, 24, D_WELL);
                followStatusDotBox = D.solid(0x52525b, 4);
                boxSurface(body, lx + 26, mY + 198, 8, 8, followStatusDotBox);
                followStatusLabel = text(body, "64 格内可选", lx + 40, mY + 192, 276, 20, 0.80, C.secondary, Align.left);
                followCountLabel = text(body, "范围 64 格", lx + cw - 136, mY + 192, 112, 20, 0.76, C.muted, Align.right);

                let listX = lx + 16, listY = mY + 10, listW = cw - 32, listH = 174;
                boxSurface(body, listX, listY, listW, listH, D_WELL);
                let nearby = nearbyPlayersForSelection();
                let info = followSelectionStatus();
                if (!nearby.length) {
                    let emptyMsg = info.anyTarget ? "目标已离开 64 格，光柱自动熄灭待机" : "64 格内暂无在线玩家";
                    text(body, emptyMsg, listX + 12, listY + Math.floor(listH / 2) - 12, listW - 24, 24, 0.84, info.anyTarget ? C.secondary : C.muted, Align.center);
                } else {
                    let rowH = 34;
                    let viewW = listW - 8, viewH = listH - 8;
                    let totalH = Math.max(viewH, nearby.length * rowH + 8);
                    let fsb = scrollBox(body, listX + 4, listY + 4, viewW, viewH, totalH);
                    followScrollPane = fsb.pane;
                    let curY = fsb.height - 4;
                    let btnW = viewW - 14;
                    let matchTarget = (!info.mixed && info.target) ? info.target.toLowerCase() : "";
                    nearby.forEach(function (p) {
                        curY -= rowH;
                        let pid = p.id;
                        let pidLower = pid.toLowerCase();
                        let initAct = !!matchTarget && matchTarget === pidLower;
                        let distStr = p.dist.toFixed(1) + " 格";
                        button(fsb.inner, "  " + pid, 2, curY + 3, btnW, 28, function () {
                            followMode = "follow";
                            followModeClearUntil = 0;
                            patch({ followTarget: pid }, true);
                        }, {
                            bg: C.card, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                            textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.84, align: Align.left,
                            active: function () {
                                let st = followSelectionStatus();
                                return !st.mixed && !!st.target && st.target.toLowerCase() === pidLower;
                            },
                            enabled: canEdit
                        });
                        let distLab = text(fsb.inner, distStr, btnW - 92, curY + 7, 84, 20, 0.78, initAct ? C.darkInk : C.secondary, Align.right);
                        followDistLabels.push({ id: pid, label: distLab, lastText: distStr, lastActive: initAct });
                    });
                    fsb.pane.validate();
                    fsb.pane.setScrollY((tabStates.follow && tabStates.follow.followScroll) || 0);
                    fsb.pane.updateVisualScroll();
                }
            } else {
                text(body, "运动", lx + 16, mY + mH - 28, isFollow ? 64 : 120, 20, 0.90, C.ink);
                if (isFollow) {
                    buildFollowModeToggle(lx + 92, mY + mH - 30);
                }
                button(body, "归中", lx + cw - 72, mY + mH - 30, 56, 22, function () {
                    patch({ pan: 0, tilt: 0 }, true);
                }, { bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.78, enabled: canEdit });
                makeSeg(body, [["静止", "STATIC"], ["左右扫", "SWING_YAW"], ["上下扫", "SWING_PITCH"], ["转圈", "ROTATE"]],
                    lx + 16, mY + 192, cw - 32, 28,
                    function () { let f = targetFixture(); return f && f.state.effect && f.state.effect.movement ? f.state.effect.movement : "STATIC"; },
                    function (val) { patch({ effect: { movement: val } }, true); });
                makeSlider(body, "水平角", "pan", -180, 180, 1, lx + 16, mY + 150, cw - 32, degFmt);
                makeSlider(body, "俯仰角", "tilt", -90, 90, 1, lx + 16, mY + 114, cw - 32, degFmt);
                makeSlider(body, "摆幅", "effect.amplitude", 0, 180, 1, lx + 16, mY + 78, cw - 32, degFmt);
                makeSlider(body, "摆速", "effect.freq", 0, 1, 0.01, lx + 16, mY + 42, cw - 32, dec2);
                makeSlider(body, "转速", "effect.rotateSpeed", -45, 45, 0.5, lx + 16, mY + 6, cw - 32, dec1);
            }
            cardTop = mY - 12;
        }

        if (isLaser) {
            let bH = 308, bY = cardTop - bH;
            boxSurface(body, lx, bY, cw, bH, D_CARD);
            text(body, "激光", lx + 16, bY + bH - 26, 220, 20, 0.90, C.ink);
            makeSeg(body, [["分束", false], ["光幕", true]], lx + 16, bY + 252, cw - 32, 26,
                function () { let f = targetFixture(); return f ? !!f.state.laserSheet : false; },
                function (val) { patch({ laserSheet: val }, true); });
            makeSlider(body, "长度", "length", 1, 64, 0.5, lx + 16, bY + 214, cw - 32, lenFmt);
            makeSlider(body, "光束数", "beamCount", 1, 32, 1, lx + 16, bY + 180, cw - 32, intFmt);
            makeSlider(body, "扇角", "fanAngle", 0, 180, 1, lx + 16, bY + 146, cw - 32, degFmt);
            makeSlider(body, "扇面旋转", "fanRoll", -180, 180, 1, lx + 16, bY + 112, cw - 32, degFmt);
            makeSlider(body, "线宽", "thickness", 0.01, 0.5, 0.005, lx + 16, bY + 78, cw - 32, dec3);
            makeSeg(body, [["频闪开", true], ["频闪关", false]], lx + 16, bY + 44, cw - 136, 26,
                function () { let f = targetFixture(); return f && f.state.effect ? !!f.state.effect.strobe : false; },
                function (val) { patch({ effect: { strobe: val } }, true); });
            makeHoldStrobeButton(body, lx + cw - 112, bY + 44, 96, 26, targetIds);
            makeSlider(body, "频闪周期", "effect.strobeTicks", 1, 40, 1, lx + 16, bY + 6, cw - 32, tickFmt);
        } else if (isBeam) {
            let bH = 308, bY = cardTop - bH;
            boxSurface(body, lx, bY, cw, bH, D_CARD);
            text(body, "光束", lx + 16, bY + bH - 26, 220, 20, 0.90, C.ink);
            let beamHalfW = Math.floor((cw - 44) / 2);
            makeSlider(body, "长度", "length", 1, 64, 0.5, lx + 16, bY + 242, beamHalfW, lenFmt);
            makeSlider(body, "扩散角", "angle", 0.5, 90, 0.5, lx + 28 + beamHalfW, bY + 242, cw - 44 - beamHalfW, degFmt);
            makeSeg(body, [["常亮", "STEADY"], ["呼吸", "BREATHE"], ["流动", "FLOW"], ["频闪", "STROBE"]],
                lx + 16, bY + 206, cw - 136, 26,
                function () { return activeRhythmMode(); },
                function (val) {
                    rhythmOverride = { idsKey: targetIds().join(","), mode: val, until: Date.now() + 800 };
                    syncRhythmPanes(val);
                    patch({ effect: { strobe: val === "STROBE", breathe: val === "BREATHE", flow: val === "FLOW" } }, true);
                });
            makeHoldStrobeButton(body, lx + cw - 112, bY + 206, 96, 26, targetIds);

            let steadyPane = makeModePane(body);

            let breathePane = makeModePane(body);
            makeSlider(breathePane, "呼吸周期", "effect.breathePeriod", 0.5, 12.0, 0.1, lx + 16, bY + 150, cw - 32, secFmt);

            let flowPane = makeModePane(body);
            text(flowPane, "方向", lx + 16, bY + 166, 56, 20, 0.80, C.secondary);
            makeSeg(flowPane, [["正向", "FORWARD"], ["反向", "REVERSE"], ["扩散", "CENTER_OUT"], ["汇聚", "CENTER_IN"]],
                lx + 76, bY + 162, cw - 92, 26,
                function () { let f = targetFixture(); return f && f.state && f.state.effect && f.state.effect.flowDirection ? f.state.effect.flowDirection : "FORWARD"; },
                function (val) { patch({ effect: { flowDirection: val } }, true); });
            makeSlider(flowPane, "流动速度", "effect.flowSpeed", 0.5, 20.0, 0.5, lx + 16, bY + 114, cw - 32, flowSpdFmt);
            makeSlider(flowPane, "亮段长度", "effect.flowWidth", 1.0, 12.0, 0.25, lx + 16, bY + 66, cw - 32, flowWidFmt);
            makeSlider(flowPane, "暗段间隔", "effect.flowGap", 0.5, 12.0, 0.25, lx + 16, bY + 18, cw - 32, flowWidFmt);

            let strobePane = makeModePane(body);
            makeSlider(strobePane, "频闪周期", "effect.strobeTicks", 1, 40, 1, lx + 16, bY + 150, cw - 32, tickFmt);

            rhythmPanes = { STEADY: steadyPane, BREATHE: breathePane, FLOW: flowPane, STROBE: strobePane };
        } else {
            let rH = 572, rY = 48;
            boxSurface(body, lx, rY, cw, rH, D_CARD);
            text(body, "亮度模式", lx + 16, rY + rH - 28, 220, 20, 0.90, C.ink);
            makeSeg(body, [["常亮", "STEADY"], ["呼吸", "BREATHE"], ["流动", "FLOW"], ["频闪", "STROBE"]],
                lx + 16, rY + 508, cw - 136, 28,
                function () { return activeRhythmMode(); },
                function (val) {
                    rhythmOverride = { idsKey: targetIds().join(","), mode: val, until: Date.now() + 800 };
                    syncRhythmPanes(val);
                    patch({ effect: { strobe: val === "STROBE", breathe: val === "BREATHE", flow: val === "FLOW" } }, true);
                });
            makeHoldStrobeButton(body, lx + cw - 112, rY + 508, 96, 28, targetIds);

            let steadyPane = makeModePane(body);

            let breathePane = makeModePane(body);
            makeSlider(breathePane, "呼吸周期", "effect.breathePeriod", 0.5, 12.0, 0.1, lx + 16, rY + 444, cw - 32, secFmt);

            let flowPane = makeModePane(body);
            text(flowPane, "方向", lx + 16, rY + 460, 56, 20, 0.80, C.secondary);
            makeSeg(flowPane, [["正向", "FORWARD"], ["反向", "REVERSE"], ["扩散", "CENTER_OUT"], ["汇聚", "CENTER_IN"]],
                lx + 76, rY + 456, cw - 92, 28,
                function () { let f = targetFixture(); return f && f.state && f.state.effect && f.state.effect.flowDirection ? f.state.effect.flowDirection : "FORWARD"; },
                function (val) { patch({ effect: { flowDirection: val } }, true); });
            makeSlider(flowPane, "流动速度", "effect.flowSpeed", 0.5, 20.0, 0.5, lx + 16, rY + 398, cw - 32, flowSpdFmt);
            makeSlider(flowPane, "亮段长度", "effect.flowWidth", 1.0, 12.0, 0.25, lx + 16, rY + 340, cw - 32, flowWidFmt);
            makeSlider(flowPane, "暗段间隔", "effect.flowGap", 0.5, 12.0, 0.25, lx + 16, rY + 282, cw - 32, flowWidFmt);

            let strobePane = makeModePane(body);
            makeSlider(strobePane, "频闪周期", "effect.strobeTicks", 1, 40, 1, lx + 16, rY + 444, cw - 32, tickFmt);

            rhythmPanes = { STEADY: steadyPane, BREATHE: breathePane, FLOW: flowPane, STROBE: strobePane };
        }

        let cH = 572, cY = 48;
        boxSurface(body, rx, cY, cw, cH, D_CARD);
        text(body, "颜色", rx + 16, cY + cH - 28, 120, 20, 0.90, C.ink);
        makeSeg(body, [["手动", "MANUAL"], ["色相渐变", "HSV_GRADIENT"]],
            rx + 16, cY + 508, cw - 32, 28,
            function () { let f = targetFixture(); return f && f.state.effect && f.state.effect.colorMode ? f.state.effect.colorMode : "MANUAL"; },
            function (val) { patch({ effect: { colorMode: val } }, true); });
        makeColorWheel(body, rx + 16, cY + 216, cw - 32, 280);
        makeSlider(body, "亮度", "alpha", 0, 255, 1, rx + 16, cY + 162, cw - 32, intFmt, function (v) {
            patch({ alpha: Math.round(v) }, false);
        });
        makeSlider(body, "渐变速度", "effect.hsvSpeed", 0, 30, 0.5, rx + 16, cY + 114, cw - 32, dec1);
        makeSlider(body, "相位", "effect.phase", 0, 360, 5, rx + 16, cY + 66, cw - 32, degFmt);
        let halfW = Math.floor((cw - 44) / 2);
        makeSlider(body, "饱和度", "effect.saturation", 0, 1, 0.01, rx + 16, cY + 18, halfW, dec2);
        makeSlider(body, "明度", "effect.value", 0, 1, 0.01, rx + 28 + halfW, cY + 18, cw - 44 - halfW, dec2);
    }

    function buildConnectionView() {
        boxSurface(body, 16, 448, 816, 228, D_PANEL);
        boxSurface(body, 16, 36, 816, 400, D_PANEL);
        boxSurface(body, 844, 36, 460, 640, D_PANEL);

        text(body, "连接", 40, 640, 220, 24, 1.24, C.ink);
        text(body, "WebSocket 地址", 40, 616, 452, 18, 0.82, C.secondary);
        text(body, "访问密钥", 584, 616, 216, 18, 0.82, C.secondary);
        let curKey = state.authKey || String(monoBridge.authKey() || "");
        addressField = field(body, state.address || String(monoBridge.endpoint()), "ws://127.0.0.1:2500/ws", 40, 576, 452, 34, 253);
        button(body, "默认", 498, 576, 74, 34, function () {
            let defAddr = String(monoBridge.endpoint());
            state.address = defAddr;
            addressField.setText(defAddr);
        }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82 });
        authKeyField = field(body, curKey, "8 位密钥", 584, 576, 216, 34, 32);
        button(body, "连接", 40, 516, 280, 40, function () {
            let addr = String(addressField.getText()).trim() || String(monoBridge.endpoint());
            let key = String(authKeyField.getText()).trim();
            state.address = addr;
            state.authKey = key;
            if (!key) { notice("请输入访问密钥", true); return; }
            monoBridge.connect(addr, key);
        }, {
            bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.92, primary: true,
            enabled: function () { return lastStatus !== "connecting" && lastStatus !== "authenticating"; }
        });
        button(body, "断开", 332, 516, 280, 40, function () {
            releaseHoldStrobe();
            pending = null; pendingDelay = null; pendingCtrlAt = 0;
            requests = {};
            monoBridge.disconnect();
        }, {
            bg: C.raised, activeBg: C.off, border: C.hairline, textColor: C.secondary, radius: 8, fontScale: 0.92,
            enabled: function () { return lastStatus !== "disconnected" && lastStatus !== "" && lastStatus !== "auth_required"; }
        });
        button(body, "返回", 624, 516, 176, 40, function () { state.showConnection = false; rebuild = true; }, {
            bg: C.card, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 8, fontScale: 0.88
        });
        let authHint = lastStatus === "auth_failed"
            ? "密钥验证失败，请核对服务端访问密钥"
            : (isConnected || monoHost.hasSavedAuthKey()
                ? "登录成功后已自动记住密钥，下次重启将自动连接"
                : "首次登录成功后自动记住密钥，下次重启自动连接");
        text(body, authHint, 40, 464, 760, 20, 0.78, lastStatus === "auth_failed" ? C.offHex : C.muted, Align.left);

        let boundStage = currentStage();
        text(body, "舞台", 40, 392, 64, 28, 1.18, C.ink);
        boxSurface(body, 112, 394, 320, 24, D_WELL);
        let stageDot = D.solid(boundStage ? C.ok : C.off, 4);
        boxSurface(body, 122, 402, 8, 8, stageDot);
        text(body, boundStage ? ("当前：" + boundStage.name) : "未绑定舞台", 136, 396, 286, 20, 0.80,
                boundStage ? C.ink : C.secondary, Align.left);
        if (state.stageId) {
            button(body, "解绑控台", 688, 390, 112, 28, function () {
                bindConsoleStage("");
            }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.80
            });
        }

        stageNameField = field(body, state.stageNameDraft || "", "舞台名称", 40, 340, 628, 34, 32);
        button(body, "创建舞台", 680, 340, 120, 34, function () {
            let name = String(stageNameField.getText()).trim();
            if (!name) { notice("请输入舞台名称", true); return; }
            state.stageNameDraft = "";
            stageNameField.setText("");
            send("stage.create", { name: name }, "已创建舞台", !state.stageId);
        }, {
            bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk,
            radius: 8, fontScale: 0.84, primary: true, enabled: connected
        });

        boxSurface(body, 40, 52, 760, 276, D_WELL);
        if (!connected()) {
            text(body, "连接服务端后管理舞台", 40, 178, 760, 24, 0.88, C.muted, Align.center);
        } else if (!state.stages.length) {
            text(body, "暂无舞台，在上方输入名称并点击「创建舞台」", 40, 178, 760, 24, 0.86, C.muted, Align.center);
        } else {
            let rowH = 44;
            let viewH = 268;
            let totalH = Math.max(viewH, state.stages.length * rowH + 8);
            let ssb = scrollBox(body, 44, 56, 752, viewH, totalH);
            stageScrollPane = ssb.pane;
            let curY = ssb.height - 4;
            let rowW = 738;
            state.stages.forEach(function (st) {
                curY -= rowH;
                let sid = String(st.id);
                let isBound = state.stageId === sid;
                boxSurface(ssb.inner, 2, curY + 3, rowW, 38,
                        D.box(isBound ? C.raised : C.card, isBound ? C.whiteBorder : C.hairline, 1, 8));
                text(ssb.inner, st.name, 16, curY + 12, 340, 20, 0.86, C.ink, Align.left);
                text(ssb.inner, (st.fixtures || 0) + " 盏", 364, curY + 12, 72, 20, 0.80, C.secondary, Align.right);
                button(ssb.inner, "绑定", 450, curY + 8, 84, 28, function () {
                    bindConsoleStage(sid);
                }, {
                    bg: C.panel, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
                    textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.80,
                    active: function () { return state.stageId === sid; }
                });
                button(ssb.inner, "绑定工具", 542, curY + 8, 120, 28, function () {
                    send("stage.giveBinder", { id: sid, player: String(monoHost.playerName()) }, "");
                }, {
                    bg: C.raised, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
                    textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.80,
                    enabled: connected
                });
                button(ssb.inner, "删", 670, curY + 8, 56, 28, function () {
                    confirmed("stage:" + sid, function () {
                        send("stage.delete", { id: sid }, "已删除舞台");
                    });
                }, {
                    bg: C.card, activeBg: C.off, border: C.hairline, hoverBorder: C.off,
                    textColor: C.muted, activeText: C.ink, radius: 6, fontScale: 0.80,
                    enabled: connected
                });
            });
            ssb.pane.validate();
            ssb.pane.setScrollY(state.stageScroll || 0);
            ssb.pane.updateVisualScroll();
        }

        text(body, "显示", 876, 608, 360, 28, 1.12, C.ink);
        button(body, "屏幕控台", 876, 552, 194, 40, function () { mount("screen"); }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return state.host === "screen"; }
        });
        button(body, "放到世界", 1078, 552, 194, 40, function () { mount("world"); }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return state.host === "world"; }
        });
        button(body, "移到眼前", 876, 504, 396, 40, recenterToPlayer, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            enabled: function () { return !state.locked; }
        });
        button(body, "多开控台", 876, 448, 396, 40, function () {
            monoHost.spawn(state.host);
        }, {
            bg: C.raised, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            enabled: function () { return Number(monoHost.count()) < Number(monoHost.maxInstances()); }
        });
        button(body, "共享控台", 876, 392, 194, 40, function () {
            monoHost.setSharedEnabled(!monoHost.sharedEnabled());
        }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return !!monoHost.sharedEnabled(); }
        });
        button(body, "记住位置", 1078, 392, 194, 40, function () {
            monoHost.setRememberPosition(!monoHost.rememberPosition());
        }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return !!monoHost.rememberPosition(); }
        });
        button(body, "锁定位置", 876, 336, 194, 40, toggleLock, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return !!state.locked; }
        });
        button(body, "减少动效", 1078, 336, 194, 40, function () { state.reduced = !state.reduced; }, {
            bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.90,
            active: function () { return state.reduced; }
        });
        savedInfoLabel = text(body, String(monoHost.lastSavedSummary()), 876, 288, 396, 22, 0.78, C.muted, Align.left);
    }

    function autoConnect(force) {
        let cur = String(monoBridge.status());
        if (!force && (cur === "connected" || cur === "connecting" || cur === "authenticating")) return;
        let addr = state.address || String(monoBridge.endpoint());
        let key = state.authKey || String(monoBridge.authKey() || "");
        if (!addr) return;
        if (!key) {
            if (force) {
                notice("请先输入访问密钥", true);
                state.showConnection = true;
                rebuild = true;
            }
            return;
        }
        state.authKey = key;
        monoBridge.connect(addr, key);
    }

    function applyLockState() {
        if (worldPanel) {
            if (state.locked) {
                if (worldHandle) {
                    worldHandle.cancel();
                    worldHandle.close();
                    worldHandle = null;
                }
                wasDraggingWorld = false;
                grip.touchable = Touchable.disabled;
            } else {
                grip.touchable = Touchable.enabled;
                if (!worldHandle) {
                    worldHandle = worldPanel.dragHandle(grip, Panel.DragMode.SPHERE);
                }
            }
        } else {
            grip.touchable = state.locked ? Touchable.disabled : Touchable.enabled;
        }
        syncButtons();
    }

    function toggleLock() {
        state.locked = !state.locked;
        applyLockState();
        if (state.host === "world" && worldPanel) {
            let now = Date.now();
            state.adjustedAt = now;
            state.savedAt = now;
            syncSharedState(true, true);
        }
        notice(state.locked ? "已锁定位置" : "已解锁位置", false);
    }

    function recenterToPlayer() {
        if (state.locked) { notice("已锁定位置，先点击右上角解锁", true); return; }
        let pose = W.playerPose();
        if (!pose) { notice("进入世界后可放置世界控台", true); return; }
        if (state.host !== "world" || !worldPanel) {
            mount("world", null, true);
            return;
        }
        let angle = pose.yaw() * Math.PI / 180, distance = 2.6;
        monoHost.setPanelPosition(worldPanel, pose.x() - Math.sin(angle) * distance, pose.y() - 0.10, pose.z() + Math.cos(angle) * distance);
        worldPanel.rotation(180 - pose.yaw(), 0, 0);
        let now = Date.now();
        state.adjustedAt = now;
        state.savedAt = now;
        syncSharedState(true, true);
    }

    function currentPoseSnapshot() {
        if (!worldPanel || !state.visible || state.host !== "world") return null;
        let raw = String(monoHost.readPanelPoseJson(worldPanel, !!state.locked));
        if (!raw) return null;
        return JSON.parse(raw);
    }

    function poseKeyOf(snap) {
        if (!snap) return "";
        return snap.dimension + "|" + snap.x + "," + snap.y + "," + snap.z + "|"
            + snap.qx + "," + snap.qy + "," + snap.qz + "," + snap.qw + "|"
            + snap.width + "x" + snap.height + "|" + (snap.locked ? 1 : 0);
    }

    function buildSpeakerRightPanel(current, ids, batchMode) {
        let sp = speakerStateOf(current);
        if (batchMode) {
            text(body, "已选 " + ids.length + " 台", 336, 636, 104, 24, 0.96, C.ink);
            button(body, "开启", 448, 632, 68, 32, function () { patchSpeaker({ enabled: true }, true); }, {
                bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.84, primary: true, enabled: canEdit
            });
            button(body, "静音", 522, 632, 68, 32, function () { patchSpeaker({ enabled: false }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, radius: 8, fontScale: 0.84, enabled: canEdit
            });
            text(body, "分组", 620, 636, 36, 24, 0.82, C.secondary);
            groupInputField = field(body, current.group || "", "组名，留空移出", 660, 632, 196, 32, 32);
            button(body, "应用", 864, 632, 64, 32, function () {
                send("fixture.setGroup", { stageId: state.stageId, ids: ids, group: String(groupInputField.getText()).trim() }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 8, fontScale: 0.82, enabled: canEdit });
        } else {
            singleNameField = field(body, current.name, "音响名称", 336, 632, 176, 32, 64);
            button(body, "改名", 518, 632, 52, 32, function () {
                let n = String(singleNameField.getText()).trim();
                if (n) send("fixture.rename", { stageId: state.stageId, id: current.id, name: n }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82, enabled: canEdit });
            text(body, "分组", 582, 636, 34, 24, 0.82, C.secondary);
            singleGroupField = field(body, current.group || "", "组名", 620, 632, 128, 32, 32);
            button(body, "应用", 754, 632, 52, 32, function () {
                send("fixture.setGroup", { stageId: state.stageId, ids: [current.id], group: String(singleGroupField.getText()).trim() }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82, enabled: canEdit });
            text(body, speakerModelLabel(current.kind) + " (" + current.x + ", " + current.y + ", " + current.z + ")", 814, 636, 226, 24, 0.78, C.muted, Align.right);
            button(body, "开启", 1052, 632, 112, 32, function () { patchSpeaker({ enabled: true }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder, textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.84,
                active: function () { let f = targetFixture(); return f ? speakerStateOf(f).enabled : false; },
                enabled: canEdit
            });
            button(body, "静音", 1172, 632, 112, 32, function () { patchSpeaker({ enabled: false }, true); }, {
                bg: C.raised, activeBg: C.off, border: C.hairline, activeBorder: C.off, textColor: C.ink, activeText: C.ink, radius: 8, fontScale: 0.84,
                active: function () { let f = targetFixture(); return f ? !speakerStateOf(f).enabled : false; },
                enabled: canEdit
            });
        }

        let lx = 336, rx = 820, cw = 472;
        let cardTop = 620;

        let chH = 160, chY = cardTop - chH;
        boxSurface(body, lx, chY, cw, chH, D_CARD);
        text(body, "声道绑定", lx + 16, chY + chH - 28, 160, 20, 0.92, C.ink);
        text(body, "当前：" + speakerChannelLabel(sp.channel), lx + 200, chY + chH - 28, cw - 216, 20, 0.82, C.secondary, Align.right);
        makeSeg(body, [["左声道 (L)", "left"], ["二合一单声道 (M)", "mono"], ["右声道 (R)", "right"]],
            lx + 16, chY + 84, cw - 32, 36,
            function () { let f = targetFixture(); return f ? speakerStateOf(f).channel : "mono"; },
            function (val) { patchSpeaker({ channel: val }, true); });
        text(body, "每个音响独立播放所绑声道，经 OpenAL 3D 空间与朝向声锥传出", lx + 16, chY + 24, cw - 32, 40, 0.78, C.muted);

        let acH = 212, acY = chY - 12 - acH;
        boxSurface(body, lx, acY, cw, acH, D_CARD);
        text(body, "声学参数", lx + 16, acY + acH - 28, 160, 20, 0.92, C.ink);
        button(body, "恢复型号默认", lx + cw - 112, acY + acH - 30, 96, 24, function () {
            patchSpeaker({ gain: 1.0, maxDistance: speakerDefaultRange(current.kind) }, true);
        }, { bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.76, enabled: canEdit });
        makeSlider(body, "独立增益", "speaker.gainPct", 0, 200, 5, lx + 16, acY + 122, cw - 32,
            function (v) { return Math.round(v) + "%"; },
            function (v) { patchSpeaker({ gain: Math.round(v) / 100.0 }, false); });
        makeSlider(body, "最大听距", "speaker.maxDistance", 8, 192, 2, lx + 16, acY + 62, cw - 32,
            function (v) { return Math.round(v) + " 格"; },
            function (v) { patchSpeaker({ maxDistance: Math.round(v) }, false); });
        text(body, "默认听距：长阵 96 格 · 落地线阵 72 格 · 短阵 64 格 · 音响 28 格", lx + 16, acY + 14, cw - 32, 24, 0.76, C.muted);

        let scH = 572, scY = cardTop - scH;
        boxSurface(body, rx, scY, cw, scH, D_CARD);
        text(body, "VideoPlayer 屏幕绑定", rx + 16, scY + scH - 28, 240, 20, 0.92, C.ink);
        button(body, "刷新列表", rx + cw - 92, scY + scH - 30, 76, 24, function () {
            rebuild = true;
        }, { bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.78 });

        boxSurface(body, rx + 16, scY + scH - 72, cw - 32, 32, D_WELL);
        let targetText = sp.videoTarget ? ("已绑定：" + sp.videoTarget) : "当前模式：自动跟随所在 VideoArea 主屏幕";
        text(body, targetText, rx + 26, scY + scH - 66, cw - 52, 20, 0.80, sp.videoTarget ? C.ink : C.secondary);

        button(body, "自动跟随当前区域屏幕", rx + 16, scY + scH - 114, cw - 32, 32, function () {
            patchSpeaker({ videoTarget: "" }, true);
        }, {
            bg: C.panel, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
            textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.82,
            active: function () { let f = targetFixture(); return f ? !speakerStateOf(f).videoTarget : false; },
            enabled: canEdit
        });

        let listX = rx + 16, listY = scY + 72, listW = cw - 32, listH = scH - 198;
        boxSurface(body, listX, listY, listW, listH, D_WELL);
        let vScreens = readVideoScreens();
        lastVideoScreensKey = videoScreensKeyOf(vScreens);
        if (!vScreens.length) {
            text(body, "当前未检测到已加载的 VideoPlayer 屏幕", listX + 12, listY + Math.floor(listH / 2) - 12, listW - 24, 24, 0.82, C.muted, Align.center);
        } else {
            let rowH = 38;
            let viewW = listW - 8, viewH = listH - 8;
            let totalH = Math.max(viewH, vScreens.length * rowH + 8);
            let ssb = scrollBox(body, listX + 4, listY + 4, viewW, viewH, totalH);
            speakerScreenScrollPane = ssb.pane;
            let curY = ssb.height - 4;
            let btnW = viewW - 14;
            vScreens.forEach(function (scr) {
                curY -= rowH;
                let sKey = String(scr.key || "");
                let statusTag = scr.playing ? "播放中" : (scr.loaded ? "已加载" : "未加载");
                let backendTag = scr.backend ? (" · " + String(scr.backend).toUpperCase()) : "";
                button(ssb.inner, "  " + sKey, 2, curY + 4, btnW, 30, function () {
                    patchSpeaker({ videoTarget: sKey }, true);
                }, {
                    bg: C.card, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                    textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.82, align: Align.left,
                    active: function () { let f = targetFixture(); return f ? speakerStateOf(f).videoTarget === sKey : false; },
                    enabled: canEdit
                });
                text(ssb.inner, statusTag + backendTag, btnW - 136, curY + 9, 128, 20, 0.74,
                    scr.playing ? C.okHex : C.muted, Align.right);
            });
            ssb.pane.validate();
            ssb.pane.updateVisualScroll();
        }

        text(body, "手动绑定 (区域/屏幕)", rx + 16, scY + 44, cw - 32, 18, 0.78, C.secondary);
        speakerTargetField = field(body, sp.videoTarget || "", "例如：main_stage/led_main", rx + 16, scY + 12, cw - 116, 30, 128);
        button(body, "绑定", rx + cw - 92, scY + 12, 76, 30, function () {
            let raw = String(speakerTargetField.getText()).trim();
            patchSpeaker({ videoTarget: raw }, true);
        }, { bg: C.raised, activeBg: C.white, border: C.strongBorder, textColor: C.ink, radius: 6, fontScale: 0.82, enabled: canEdit });
    }

    function buildMicRightPanel(current, ids, batchMode) {
        let m = micStateOf(current);
        let isHandheld = current.kind === "handheld_mic";
        if (batchMode) {
            text(body, "已选 " + ids.length + " 支", 336, 636, 104, 24, 0.96, C.ink);
            button(body, "开麦", 448, 632, 68, 32, function () { patchMic({ enabled: true }, true); }, {
                bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 8, fontScale: 0.84, primary: true, enabled: canEdit
            });
            button(body, "静音", 522, 632, 68, 32, function () { patchMic({ enabled: false }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, radius: 8, fontScale: 0.84, enabled: canEdit
            });
            button(body, "锁定", 604, 632, 68, 32, function () { patchMic({ locked: true }, true); }, {
                bg: C.card, activeBg: C.off, border: C.hairline, textColor: C.secondary, radius: 8, fontScale: 0.84, enabled: canEdit
            });
            button(body, "解锁", 678, 632, 68, 32, function () { patchMic({ locked: false }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.ink, radius: 8, fontScale: 0.84, enabled: canEdit
            });
        } else {
            singleNameField = field(body, current.name, "麦克风名称", 336, 632, 184, 32, 64);
            button(body, "改名", 526, 632, 54, 32, function () {
                let n = String(singleNameField.getText()).trim();
                if (n) send("mic.rename", { stageId: state.stageId, id: current.id, name: n }, "");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.82, enabled: canEdit });
            let locTag = isHandheld ? "手持无线" : ("(" + current.x + ", " + current.y + ", " + current.z + ")");
            text(body, micModelLabel(current.kind) + " · " + locTag, 592, 636, 444, 24, 0.80, C.muted, Align.right);
            button(body, "开麦", 1052, 632, 112, 32, function () { patchMic({ enabled: true }, true); }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder, textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.84,
                active: function () { let f = targetFixture(); return f ? micStateOf(f).enabled : false; },
                enabled: canEdit
            });
            button(body, "静音", 1172, 632, 112, 32, function () { patchMic({ enabled: false }, true); }, {
                bg: C.raised, activeBg: C.off, border: C.hairline, activeBorder: C.off, textColor: C.ink, activeText: C.ink, radius: 8, fontScale: 0.84,
                active: function () { let f = targetFixture(); return f ? !micStateOf(f).enabled : false; },
                enabled: canEdit
            });
        }

        let lx = 336, rx = 820, cw = 472;
        let cardTop = 620;

        let stH = 264, stY = cardTop - stH;
        boxSurface(body, lx, stY, cw, stH, D_CARD);
        text(body, "占麦状态与安全控制", lx + 16, stY + stH - 28, 220, 20, 0.92, C.ink);
        boxSurface(body, lx + 16, stY + stH - 76, cw - 32, 38, D_WELL);
        let statusDot = D.solid(micStatusColor(m), 5);
        boxSurface(body, lx + 28, stY + stH - 62, 10, 10, statusDot);
        let holderText = m.locked ? "已锁定禁用"
            : (m.activeUserName ? ((isHandheld ? "当前手持：" : "当前占麦：") + m.activeUserName) : "当前空闲");
        text(body, holderText, lx + 46, stY + stH - 68, cw - 178, 22, 0.86, m.locked ? C.offHex : C.ink);
        if (!batchMode) {
            button(body, isHandheld ? "强制闭麦" : "踢出占麦", lx + cw - 118, stY + stH - 71, 94, 28, function () {
                send("mic.kick", { stageId: state.stageId, id: current.id }, "");
            }, {
                bg: C.card, activeBg: C.off, border: C.strongBorder, hoverBorder: C.off, textColor: C.ink, radius: 6, fontScale: 0.78,
                enabled: function () { return canEdit() && !!micStateOf(current).activeUserName; }
            });
        }

        text(body, "耳返监听（演出者听自己扩音）", lx + 16, stY + 146, 260, 20, 0.84, C.secondary);
        makeSeg(body, [["耳返关闭", false], ["耳返开启", true]],
            lx + 16, stY + 106, cw - 32, 34,
            function () { let f = targetFixture(); return f ? micStateOf(f).earMonitor : false; },
            function (val) { patchMic({ earMonitor: !!val }, true); });

        text(body, "权限锁定（禁用所有玩家使用此麦）", lx + 16, stY + 66, 280, 20, 0.84, C.secondary);
        makeSeg(body, [["正常可用", false], ["锁定禁用", true]],
            lx + 16, stY + 24, cw - 32, 34,
            function () { let f = targetFixture(); return f ? micStateOf(f).locked : false; },
            function (val) { patchMic({ locked: !!val }, true); });

        let gnH = 160, gnY = stY - 12 - gnH;
        boxSurface(body, lx, gnY, cw, gnH, D_CARD);
        text(body, "拾音增益", lx + 16, gnY + gnH - 28, 160, 20, 0.92, C.ink);
        button(body, "恢复 100%", lx + cw - 96, gnY + gnH - 30, 80, 24, function () {
            patchMic({ gain: 1.0 }, true);
        }, { bg: C.raised, activeBg: C.white, border: C.hairline, textColor: C.secondary, radius: 6, fontScale: 0.76, enabled: canEdit });
        makeSlider(body, "麦克风增益", "mic.gainPct", 0, 200, 5, lx + 16, gnY + 72, cw - 32,
            function (v) { return Math.round(v) + "%"; },
            function (v) { patchMic({ gain: Math.round(v) / 100.0 }, false); });
        text(body, "声音经 Simple Voice Chat 采集后推送至本舞台所有已开启音响", lx + 16, gnY + 20, cw - 32, 24, 0.76, C.muted);

        let rhH = 572, rhY = cardTop - rhH;
        boxSurface(body, rx, rhY, cw, rhH, D_CARD);
        text(body, "发放舞台无线麦克风", rx + 16, rhY + rhH - 28, 240, 20, 0.92, C.ink);
        button(body, "发给自己", rx + cw - 108, rhY + rhH - 30, 92, 26, function () {
            send("mic.giveHandheld", { stageId: state.stageId, player: String(monoHost.playerName()) }, "");
        }, { bg: C.white, activeBg: C.white, border: C.whiteBorder, textColor: C.darkInk, activeText: C.darkInk, radius: 6, fontScale: 0.78, primary: true, enabled: canEditStage });

        let pListX = rx + 16, pListY = rhY + 74, pListW = cw - 32, pListH = rhH - 120;
        boxSurface(body, pListX, pListY, pListW, pListH, D_WELL);
        let online = Array.isArray(state.players) ? state.players : [];
        if (!online.length) {
            text(body, "当前无在线玩家", pListX + 12, pListY + Math.floor(pListH / 2) - 12, pListW - 24, 24, 0.84, C.muted, Align.center);
        } else {
            let rowH = 38;
            let viewW = pListW - 8, viewH = pListH - 8;
            let totalH = Math.max(viewH, online.length * rowH + 8);
            let psb = scrollBox(body, pListX + 4, pListY + 4, viewW, viewH, totalH);
            let curY = psb.height - 4;
            let rowW = viewW - 14;
            online.forEach(function (pl) {
                curY -= rowH;
                let pName = String(pl.id || "");
                boxSurface(psb.inner, 2, curY + 3, rowW, 32, D.box(C.card, C.hairline, 1, 6));
                text(psb.inner, pName, 14, curY + 9, rowW - 116, 20, 0.84, C.ink, Align.left);
                button(psb.inner, "发放无线麦", rowW - 94, curY + 6, 86, 26, function () {
                    send("mic.giveHandheld", { stageId: state.stageId, player: pName }, "");
                }, {
                    bg: C.raised, activeBg: C.white, border: C.strongBorder, activeBorder: C.whiteBorder,
                    textColor: C.ink, activeText: C.darkInk, radius: 6, fontScale: 0.78, enabled: canEditStage
                });
            });
            psb.pane.validate();
            psb.pane.updateVisualScroll();
        }

        if (!batchMode && isHandheld) {
            button(body, "删除该无线麦克风记录", rx + 16, rhY + 18, cw - 32, 36, function () {
                confirmed("mic-del:" + current.id, function () {
                    send("mic.deleteHandheld", { stageId: state.stageId, id: current.id }, "已删除无线麦");
                });
            }, {
                bg: C.card, activeBg: C.off, border: C.hairline, hoverBorder: C.off,
                textColor: C.secondary, activeText: C.ink, radius: 8, fontScale: 0.82, enabled: canEdit
            });
        } else {
            text(body, "落地麦架由舞台绑定器接入，玩家靠近右键占麦、离麦或自动释放", rx + 16, rhY + 24, cw - 32, 24, 0.76, C.muted);
        }
    }

    function currentViewSnapshot() {
        let t = tabStates[state.kind] || { selected: [], focusedId: null, collapsed: {} };
        let col = [];
        let cMap = t.collapsed || {};
        let cKeys = Object.keys(cMap).sort();
        for (let i = 0; i < cKeys.length; i++) {
            if (cMap[cKeys[i]]) col.push(cKeys[i]);
        }
        return {
            kind: state.kind,
            stageId: state.stageId || "",
            showConnection: !!state.showConnection,
            scenePage: Math.max(0, state.scenePage | 0),
            focusedId: t.focusedId ? String(t.focusedId) : "",
            selected: Array.isArray(t.selected) ? t.selected.slice() : [],
            collapsed: col
        };
    }

    function viewKeyOf(v) {
        if (!v) return "";
        return v.kind + "|" + (v.stageId || "") + "|" + (v.showConnection ? 1 : 0) + "|" + v.scenePage + "|"
            + (v.focusedId || "") + "|" + v.selected.join(",") + "|" + v.collapsed.join(",");
    }

    function syncSharedView(force) {
        if (applyingRemote || state.disposed || !monoHost.sharedEnabled()) return;
        if (state.host !== "world" || !worldPanel) return;
        let v = currentViewSnapshot();
        let vk = viewKeyOf(v);
        if (!force && vk === lastPublishedViewKey) return;
        let sid = String(monoHost.sharedId());
        let id = sid || ("slot:" + displayNum);
        let payload = {
            id: id,
            updatedByName: String(monoHost.playerName()),
            kind: v.kind,
            stageId: v.stageId,
            showConnection: v.showConnection,
            scenePage: v.scenePage,
            focusedId: v.focusedId,
            selected: v.selected,
            collapsed: v.collapsed
        };
        if (monoHost.recordView(JSON.stringify(payload))) {
            lastPublishedViewKey = vk;
        }
    }

    function syncSharedState(force, persistNow) {
        if (applyingRemote || state.disposed) return;
        let snap = currentPoseSnapshot();
        if (!snap) return;
        let key = poseKeyOf(snap);
        if (!force && key === lastPublishedPoseKey) return;
        let now = Date.now();
        if (!force && now - lastSharedPushAt < 100) return;
        if (key !== lastPublishedPoseKey) {
            state.adjustedAt = now;
            state.savedAt = now;
        } else {
            if (!state.adjustedAt) state.adjustedAt = now;
            if (!state.savedAt) state.savedAt = state.adjustedAt;
        }
        let sid = String(monoHost.sharedId());
        let view = currentViewSnapshot();
        let payload = {
            id: sid || ("slot:" + displayNum),
            slot: displayNum,
            ownerName: isRemote ? ownerName : String(monoHost.playerName()),
            updatedByName: String(monoHost.playerName()),
            dimension: snap.dimension,
            x: snap.x, y: snap.y, z: snap.z,
            qx: snap.qx, qy: snap.qy, qz: snap.qz, qw: snap.qw,
            width: snap.width, height: snap.height,
            locked: snap.locked,
            kind: view.kind,
            stageId: view.stageId,
            showConnection: view.showConnection,
            scenePage: view.scenePage,
            focusedId: view.focusedId,
            selected: view.selected,
            collapsed: view.collapsed,
            adjustedAt: state.adjustedAt,
            savedAt: state.savedAt
        };
        lastSharedPushAt = now;
        let sent = !!monoHost.recordPose(JSON.stringify(payload), !!persistNow);
        if (sent) {
            lastPublishedPoseKey = key;
            lastPublishedViewKey = viewKeyOf(view);
            if (sid) lastPublishedId = sid;
        }
    }

    function unpublishIfTemporary() {
        if (!isRemote && lastPublishedId && lastPublishedId.indexOf("slot:") !== 0) {
            monoHost.unpublishTemporary(lastPublishedId);
            lastPublishedId = "";
            lastPublishedPoseKey = "";
            lastPublishedViewKey = "";
        }
    }

    function republish() {
        if (isRemote || state.disposed) return;
        lastPublishedPoseKey = "";
        lastPublishedViewKey = "";
        syncSharedState(true, true);
    }

    function applySharedData(d, isInit) {
        if (!d) return;
        applyingRemote = true;
        try {
            let viewChanged = false;
            if (d.stageId !== undefined) {
                let nextStage = d.stageId ? String(d.stageId) : "";
                if (nextStage !== state.stageId) {
                    if (!isInit) {
                        saveScrolls();
                        releaseHoldStrobe();
                        flush();
                        confirmation = null;
                        rhythmOverride = null;
                    }
                    state.stageId = nextStage;
                    state.scenePage = 0;
                    clearTabSelections();
                    if (!isRemote) monoHost.recordStageId(state.stageId);
                    viewChanged = true;
                }
            }
            if (d.kind && tabStates[d.kind] && d.kind !== state.kind) {
                if (!isInit) {
                    saveScrolls();
                    releaseHoldStrobe();
                    flush();
                    confirmation = null;
                    rhythmOverride = null;
                }
                state.kind = d.kind;
                viewChanged = true;
            }
            if (d.showConnection !== undefined) {
                let nextConn = !!d.showConnection;
                if (nextConn !== !!state.showConnection) {
                    if (!isInit) saveScrolls();
                    state.showConnection = nextConn;
                    viewChanged = true;
                }
            }
            if (d.scenePage !== undefined && isFinite(Number(d.scenePage))) {
                let nextPage = Math.max(0, Math.round(Number(d.scenePage)));
                if (nextPage !== state.scenePage) {
                    state.scenePage = nextPage;
                    viewChanged = true;
                }
            }
            let ts = tabStates[state.kind];
            if (ts) {
                if (Array.isArray(d.selected)) {
                    let nextSel = [];
                    for (let i = 0; i < d.selected.length; i++) {
                        let id = String(d.selected[i] || "");
                        if (id && nextSel.indexOf(id) < 0) nextSel.push(id);
                    }
                    if (nextSel.join(",") !== ts.selected.join(",")) {
                        ts.selected = nextSel;
                        viewChanged = true;
                    }
                }
                if (d.focusedId !== undefined) {
                    let nextFocus = d.focusedId ? String(d.focusedId) : null;
                    if (nextFocus !== ts.focusedId) {
                        ts.focusedId = nextFocus;
                        viewChanged = true;
                    }
                }
                if (Array.isArray(d.collapsed)) {
                    let nextColMap = {};
                    let nextColArr = [];
                    for (let i = 0; i < d.collapsed.length; i++) {
                        let gName = String(d.collapsed[i] || "");
                        if (gName && !nextColMap[gName]) {
                            nextColMap[gName] = true;
                            nextColArr.push(gName);
                        }
                    }
                    nextColArr.sort();
                    let curColArr = Object.keys(ts.collapsed || {}).filter(function (k) { return !!ts.collapsed[k]; }).sort();
                    if (nextColArr.join(",") !== curColArr.join(",")) {
                        ts.collapsed = nextColMap;
                        viewChanged = true;
                    }
                }
            }
            if (d.locked !== undefined) {
                state.locked = !!d.locked;
            }
            if (isFinite(Number(d.adjustedAt)) && Number(d.adjustedAt) > 0) {
                state.adjustedAt = Number(d.adjustedAt);
            }
            if (isFinite(Number(d.savedAt)) && Number(d.savedAt) > 0) {
                state.savedAt = Number(d.savedAt);
            }
            if (worldPanel) {
                let dragging = !!(worldHandle && worldHandle.dragging());
                if (!dragging && isFinite(Number(d.x)) && isFinite(Number(d.y)) && isFinite(Number(d.z))) {
                    let nw = Number(d.width) || 3.4, nh = Number(d.height) || (3.4 * (HEIGHT / WIDTH));
                    monoHost.applyPanelPose(
                        worldPanel,
                        Number(d.x), Number(d.y), Number(d.z),
                        isFinite(Number(d.qx)) ? Number(d.qx) : 0,
                        isFinite(Number(d.qy)) ? Number(d.qy) : 0,
                        isFinite(Number(d.qz)) ? Number(d.qz) : 0,
                        isFinite(Number(d.qw)) ? Number(d.qw) : 1,
                        nw, nh
                    );
                }
                applyLockState();
            } else {
                syncButtons();
            }
            let snap = currentPoseSnapshot();
            if (snap) lastPublishedPoseKey = poseKeyOf(snap);
            lastPublishedViewKey = viewKeyOf(currentViewSnapshot());
            if (viewChanged && !isInit) {
                rebuild = true;
            }
        } finally {
            applyingRemote = false;
        }
    }

    function applySharedUpdate() {
        if (state.disposed) return;
        let raw = String(monoHost.pullRemoteState());
        if (!raw) return;
        applySharedData(JSON.parse(raw), false);
    }

    function mountSharedWorld() {
        if (state.disposed) return;
        let raw = String(monoHost.pullRemoteState());
        if (!raw) return;
        let d = JSON.parse(raw);
        applySharedData(d, false);
        mount("world", d, false, true);
    }

    function syncHostBar() {
        if (savedInfoLabel) {
            savedInfoLabel.setText(String(monoHost.lastSavedSummary()));
        }
        if (isRemote) return;
        let list = JSON.parse(String(monoHost.summaryJson()));
        if (titleLabel) {
            titleLabel.setText(list.length > 1 ? ("MonoKit 控台 #" + displayNum) : "MonoKit 控台");
        }
        buttons = buttons.filter(function (b) { return !b.element.isDescendantOf(switcherGroup); });
        switcherGroup.clearChildren();
        if (list.length <= 1) {
            syncButtons();
            return;
        }
        Runtime.withScene(uiScene, run(function () {
            let sx = 0;
            for (let i = 0; i < list.length; i++) {
                let item = list[i];
                let isSelf = item.id === instanceId;
                let targetId = item.id;
                button(switcherGroup, "#" + item.id, sx, 0, 34, 32, function () {
                    if (!isSelf) monoHost.focus(targetId);
                }, {
                    bg: item.visible ? C.raised : C.card,
                    activeBg: C.white,
                    border: item.visible ? C.strongBorder : C.hairline,
                    activeBorder: C.whiteBorder,
                    textColor: item.visible ? C.ink : C.muted,
                    activeText: C.darkInk,
                    radius: 8, fontScale: 0.78,
                    active: function () { return isSelf; }
                });
                sx += 37;
            }
        }));
        syncButtons();
    }

    function renderPage() {
        saveScrolls();
        if (heldStrobe) releaseHoldStrobe();
        if (addressField) state.address = String(addressField.getText());
        if (authKeyField) state.authKey = String(authKeyField.getText());
        if (stageNameField) state.stageNameDraft = String(stageNameField.getText());
        buttons = buttons.filter(function (b) { return !b.element.isDescendantOf(body); });
        body.clearChildren();
        controls = [];
        swatches = [];
        colorWheels = [];
        listScrollPane = null;
        listScrollKind = "";
        stageScrollPane = null;
        speakerScreenScrollPane = null;
        speakerTargetField = null;
        followScrollPane = null;
        followDistLabels = [];
        followStatusLabel = null;
        followStatusDotBox = null;
        followCountLabel = null;
        rhythmPanes = null;
        sceneNameField = addressField = authKeyField = stageNameField = groupInputField = singleNameField = singleGroupField = savedInfoLabel = null;
        Runtime.withScene(uiScene, run(function () {
            buildConsole();
        }));
        refreshControls();
        lastFollowKey = (state.kind === "follow" && !state.showConnection) ? followUiKey() : "";
        rebuild = false;
        syncSharedView(false);
    }

    function releaseHost() {
        releaseHoldStrobe();
        if (inputLease) { inputLease.dispose(); inputLease = null; }
        if (worldHandle) { worldHandle.close(); worldHandle = null; }
        if (worldPanel) { worldPanel.close(); worldPanel = null; }
        if (root.getScene()) root.getScene().unfocus(root);
        root.remove();
    }
    function mount(host, explicitPose, ignoreRemembered, fromServer) {
        let savedPose = explicitPose || null;
        let fromLocalMemory = false;
        if (!savedPose && !isRemote && host === "world" && !ignoreRemembered) {
            let rawPending = String(monoHost.pullPendingWorldState());
            if (rawPending) {
                savedPose = JSON.parse(rawPending);
                fromServer = true;
                applySharedData(savedPose, false);
            } else {
                let rawMem = String(monoHost.rememberedPoseJson());
                if (rawMem) {
                    savedPose = JSON.parse(rawMem);
                    fromLocalMemory = true;
                }
            }
        }
        let pose = (!savedPose && host === "world") ? W.playerPose() : null;
        if (!savedPose && host === "world" && !pose) { notice("进入世界后可放置世界控台", true); return; }
        if (host === "screen") {
            unpublishIfTemporary();
            monoHost.beforeScreenMount(instanceId);
        }
        releaseHost();
        state.host = host;
        state.visible = true;
        opening = (state.reduced || isRemote || !!explicitPose) ? 1 : 0;
        lastScreenW = lastScreenH = lastReveal = -1;
        wasDraggingWorld = false;
        if (host === "screen") {
            mainScene.root.addChild(root);
            inputLease = Packages.com.github.squi2rel.arc.runtime.ArcClientRuntime.captureInput(root);
            grip.touchable = Touchable.disabled;
        } else {
            uiScene.root.addChild(root);
            root.setScale(1);
            root.setPosition(0, 0);
            if (savedPose) {
                let pw = Number(savedPose.width) || 3.4, ph = Number(savedPose.height) || (3.4 * (HEIGHT / WIDTH));
                worldPanel = W.attach(uiScene)
                    .position(Number(savedPose.x), Number(savedPose.y), Number(savedPose.z))
                    .size(pw, ph).renderMode(Panel.RenderMode.DIRECT)
                    .renderStage(Panel.RenderStage.AFTER_WORLD).vrInputMode(Panel.VrInputMode.AUTO);
                monoHost.applyPanelPose(
                    worldPanel,
                    Number(savedPose.x), Number(savedPose.y), Number(savedPose.z),
                    isFinite(Number(savedPose.qx)) ? Number(savedPose.qx) : 0,
                    isFinite(Number(savedPose.qy)) ? Number(savedPose.qy) : 0,
                    isFinite(Number(savedPose.qz)) ? Number(savedPose.qz) : 0,
                    isFinite(Number(savedPose.qw)) ? Number(savedPose.qw) : 1,
                    pw, ph
                );
                if (savedPose.locked !== undefined) state.locked = !!savedPose.locked;
                if (isFinite(Number(savedPose.adjustedAt)) && Number(savedPose.adjustedAt) > 0) state.adjustedAt = Number(savedPose.adjustedAt);
                if (isFinite(Number(savedPose.savedAt)) && Number(savedPose.savedAt) > 0) state.savedAt = Number(savedPose.savedAt);
            } else {
                let slot = ignoreRemembered ? 0 : Number(monoHost.worldSlot(instanceId));
                let side = slot === 0 ? 0 : ((slot % 2 === 1 ? 1 : -1) * Math.ceil(slot / 2) * 3.6);
                let angle = pose.yaw() * Math.PI / 180, distance = 2.6, width = 3.4;
                let fx = -Math.sin(angle), fz = Math.cos(angle);
                let rx = -Math.cos(angle), rz = -Math.sin(angle);
                worldPanel = W.attach(uiScene)
                    .position(pose.x() + fx * distance + rx * side, pose.y() - 0.10, pose.z() + fz * distance + rz * side)
                    .rotation(180 - pose.yaw(), 0, 0).size(width, width * (HEIGHT / WIDTH)).renderMode(Panel.RenderMode.DIRECT)
                    .renderStage(Panel.RenderStage.AFTER_WORLD).vrInputMode(Panel.VrInputMode.AUTO);
            }
            worldPanel.twoSided = true;
            worldPanel.interactive = true;
            worldPanel.depthTest = true;
            worldPanel.anchor(Panel.AnchorMode.ABSOLUTE);
            applyLockState();
        }
        if (hostButton) hostButton.setText(host === "world" ? "返回屏幕" : "放到世界");
        monoHost.syncState(instanceId, state.host, true);
        if (host === "world") {
            let alreadyOnServer = !!fromServer || isRemote || (fromLocalMemory && !!monoHost.hasServerSlot());
            if (alreadyOnServer) {
                let snap = currentPoseSnapshot();
                if (snap) lastPublishedPoseKey = poseKeyOf(snap);
                lastPublishedViewKey = viewKeyOf(currentViewSnapshot());
            } else {
                let now = Date.now();
                state.adjustedAt = now;
                state.savedAt = now;
                syncSharedState(true, true);
            }
        }
        syncButtons();
    }
    function hide() {
        if (state.disposed || !state.visible) return;
        saveScrolls();
        flush();
        unpublishIfTemporary();
        releaseHost();
        state.visible = false;
        monoHost.syncState(instanceId, state.host, false);
    }
    function show() {
        if (!state.disposed && !state.visible) {
            mount(state.host);
            autoConnect(false);
        }
    }
    function toggle() {
        if (state.disposed) return;
        if (state.visible) hide();
        else show();
    }

    function update() {
        if (state.disposed) return;
        let now = Date.now();
        if ((pending || pendingSpeaker) && now - pendingAt >= 60) { flush(); pendingAt = 0; }
        if (pendingDelay && now - pendingCtrlAt >= 80) { flushCtrl(); }
        if (!state.visible) return;

        let hostVer = Number(monoHost.layoutVersion());
        if (hostVer !== lastHostVer) {
            lastHostVer = hostVer;
            syncHostBar();
        }

        let statVer = Number(monoBridge.statusVersion());
        if (statVer !== lastStatVer) {
            lastStatVer = statVer;
            let bridgeKey = String(monoBridge.authKey() || "");
            if (bridgeKey && (!authKeyField || (uiScene.getKeyboardFocus() !== authKeyField && mainScene.getKeyboardFocus() !== authKeyField))) {
                if (bridgeKey !== state.authKey) {
                    state.authKey = bridgeKey;
                    if (authKeyField) authKeyField.setText(bridgeKey);
                }
            }
            let status = String(monoBridge.status());
            if (status !== lastStatus) {
                let ok = status === "connected";
                isConnected = ok;
                let names = {
                    disconnected: "未连接", connecting: "连接中", authenticating: "验证中",
                    auth_required: "需要密钥", auth_failed: "密钥错误",
                    connected: "已连接", invalid_connection: "地址无效",
                    connect_failed: "连接失败", connection_lost: "已断开", invalid_response: "响应无效"
                };
                statusBadge.setText(names[status] || status);
                statusBadge.setColor(colorObj(ok ? C.ink : (status === "auth_failed" ? C.offHex : C.secondary)));
                statusDotBox.setBg(ok ? C.ok : C.off);
                if (!ok && lastStatus === "connected") {
                    releaseHoldStrobe();
                    pending = null; pendingSpeaker = null; pendingDelay = null; pendingCtrlAt = 0;
                    rhythmOverride = null;
                    followModeClearUntil = 0;
                    lastFollowKey = "";
                    requests = {};
                    notice("连接已断开", true);
                }
                if (status === "connect_failed") notice("连接失败，检查服务端是否已启动", true);
                if (status === "auth_failed") notice("访问密钥错误，请核对后重新连接", true);
                if (ok && lastStatus !== "") {
                    if (state.showConnection && state.stageId) { state.showConnection = false; rebuild = true; }
                }
                if (!state.showConnection && (ok || status === "connect_failed" || status === "connection_lost"
                        || status === "connecting" || status === "authenticating"
                        || status === "auth_required" || status === "auth_failed")) {
                    rebuild = true;
                }
                if (state.showConnection && (ok || status === "auth_failed" || status === "auth_required")) {
                    rebuild = true;
                }
                lastStatus = status;
                if (savedInfoLabel) savedInfoLabel.setText(String(monoHost.lastSavedSummary()));
                refreshControls();
            }
        }

        let snapVer = Number(monoBridge.snapshotVersion());
        if (snapVer !== lastSnapVer) {
            lastSnapVer = snapVer;
            let snapshot = JSON.parse(String(monoBridge.snapshot()));
            state.serverVersion = snapshot.version || 1;
            state.stages = snapshot.stages || [];
            state.fixtures = snapshot.fixtures || [];
            state.controllers = snapshot.controllers || {};
            state.stageControllers = snapshot.stageControllers || {};
            state.scenes = snapshot.scenes || [];
            state.clients = snapshot.clients || [];
            state.players = snapshot.players || [];
            stagesById = Object.create(null);
            for (let i = 0; i < state.stages.length; i++) {
                let st = state.stages[i];
                stagesById[st.id] = st;
            }
            fixturesById = Object.create(null);
            for (let i = 0; i < state.fixtures.length; i++) {
                let f = state.fixtures[i];
                fixturesById[f.id] = f;
            }
            if (state.stageId && state.serverVersion >= 3 && !stagesById[state.stageId]) {
                state.stageId = "";
                state.scenePage = 0;
                clearTabSelections();
                if (!isRemote) monoHost.recordStageId("");
                rebuild = true;
            }
            if (Array.isArray(snapshot.fixtures)) {
                for (let k = 0; k < KINDS.length; k++) {
                    let kid = KINDS[k].id;
                    let ts = tabStates[kid];
                    ts.selected = ts.selected.filter(function (id) {
                        let f = fixture(id);
                        return f && matchesTabKind(f, kid) && f.stageId === state.stageId;
                    });
                    if (ts.focusedId && (!fixture(ts.focusedId) || !matchesTabKind(fixture(ts.focusedId), kid) || fixture(ts.focusedId).stageId !== state.stageId)) {
                        ts.focusedId = null;
                    }
                }
            }
            let stagesKey = JSON.stringify(state.stages.map(function (s) {
                return [s.id, s.name, s.fixtures || 0];
            }));
            if (stagesKey !== lastStagesKey) {
                lastStagesKey = stagesKey;
                saveScrolls();
                rebuild = true;
            }
            let structure = JSON.stringify([
                stageFixtures().map(function (f) {
                    let spTarget = f.speaker ? (f.speaker.videoTarget || "") : "";
                    let spCh = f.speaker ? (f.speaker.channel || "") : "";
                    let micUser = f.microphone ? (f.microphone.activeUserName || "") : "";
                    let micLock = f.microphone ? !!f.microphone.locked : false;
                    let micMon = f.microphone ? !!f.microphone.earMonitor : false;
                    return [f.id, f.name, f.kind, f.group || "", !!f.vertical, f.stageId || "", spTarget, spCh, micUser, micLock, micMon];
                }),
                stageScenes().map(function (s) { return [s.id, s.name, s.stageId || ""]; })
            ]);
            if (structure !== lastStructure) {
                lastStructure = structure;
                if (!state.showConnection) { saveScrolls(); rebuild = true; }
            }
            if (state.kind === "follow" && !state.showConnection) {
                let nextFollowKey = followUiKey();
                if (nextFollowKey !== lastFollowKey) {
                    lastFollowKey = nextFollowKey;
                    saveScrolls();
                    rebuild = true;
                }
            }
            if (isConnected && state.serverVersion < 3) {
                notice("服务端插件版本过旧，请更新插件并重启", true);
            }
            refreshControls();
        }

        if (monoBridge.hasResultsFor(instanceId)) {
            for (let i = 0; i < 32; i++) {
                let response = String(monoBridge.pollFor(instanceId));
                if (!response) break;
                let result = JSON.parse(response), record = requests[result.requestId];
                delete requests[result.requestId];
                if (!result.ok) {
                    notice(result.message || "操作失败", true);
                    if (rhythmOverride) { rhythmOverride = null; syncRhythmPanes(activeRhythmMode()); syncButtons(); }
                    if (followModeClearUntil > 0) { followModeClearUntil = 0; rebuild = true; }
                } else {
                    if (record && record.autoBind && result.stageId && !state.stageId) {
                        state.stageId = String(result.stageId);
                        state.scenePage = 0;
                        clearTabSelections();
                        if (!isRemote) monoHost.recordStageId(state.stageId);
                        syncSharedView(true);
                        rebuild = true;
                    }
                    if (result.message || (record && record.label)) notice(result.message || record.label, false);
                }
            }
        }
        if (rhythmOverride && now > rhythmOverride.until) {
            rhythmOverride = null;
            syncRhythmPanes(activeRhythmMode());
            syncButtons();
        }
        if (followModeClearUntil > 0 && now > followModeClearUntil) {
            followModeClearUntil = 0;
            if (state.kind === "follow" && !state.showConnection) {
                let nextFollowKey = followUiKey();
                if (nextFollowKey !== lastFollowKey) {
                    lastFollowKey = nextFollowKey;
                    rebuild = true;
                }
            }
        }
        if (rebuild && (!heldStrobe || !isConnected || !hasBoundStage() || state.showConnection)) renderPage();
        if (now >= nextRenderStatus) {
            nextRenderStatus = now + 500;
            renderLabel.setText(String(monoBridge.renderStatus()));
            if (state.kind === "speaker" && !state.showConnection && !isTypingTextField()) {
                let nextScreensKey = videoScreensKeyOf(readVideoScreens());
                if (nextScreensKey !== lastVideoScreensKey) {
                    lastVideoScreensKey = nextScreensKey;
                    saveScrolls();
                    rebuild = true;
                }
            }
            let reqIds = Object.keys(requests);
            for (let i = 0; i < reqIds.length; i++) {
                let id = reqIds[i];
                if (now - requests[id].at > 8000) { delete requests[id]; notice("服务端无响应", true); }
            }
            if (now > noticeUntil && (isConnected || noticeUntil)) {
                let online = 0;
                for (let i = 0; i < state.clients.length; i++) { if (state.clients[i].connected) online++; }
                let bound = currentStage();
                let prefix = bound ? (bound.name + " · 灯具 " + stageFixtures().length) : "未绑定舞台";
                noticeLabel.setText(prefix + " · 在线 " + online);
                noticeLabel.setColor(colorObj(C.muted));
                noticeUntil = 0;
            }
        }
        if (opening < 1) {
            let delta = Math.min(0.05, Number(Core.graphics.getDeltaTime()));
            opening = state.reduced ? 1 : Math.min(1, opening + delta / 0.16);
        }
        let reveal = state.reduced ? 1 : 1 - Math.pow(1 - opening, 3);
        if (reveal !== lastReveal) {
            root.color.a = reveal;
            lastReveal = reveal;
            if (state.host === "screen") lastScreenW = -1;
        }
        if (state.host === "screen") {
            let w = Number(mainScene.getWidth()), h = Number(mainScene.getHeight());
            if (w !== lastScreenW || h !== lastScreenH) {
                lastScreenW = w; lastScreenH = h;
                let sc = Math.max(0.05, Math.min(1.4, (w - 20) / WIDTH, (h - 20) / HEIGHT));
                root.setScale(sc);
                root.setPosition((w - WIDTH * sc) / 2, (h - HEIGHT * sc) / 2 - (1 - reveal) * 6);
            }
        } else if (worldPanel) {
            let draggingNow = !!(worldHandle && worldHandle.dragging());
            let dragEnded = wasDraggingWorld && !draggingNow;
            wasDraggingWorld = draggingNow;
            if (!state.locked) {
                let interval = draggingNow ? 80 : 200;
                if (dragEnded || now - lastPoseCheckAt >= interval) {
                    lastPoseCheckAt = now;
                    syncSharedState(dragEnded, dragEnded);
                }
            }
        }
    }

    function dispose() {
        if (state.disposed) return;
        state.disposed = true;
        releaseHoldStrobe();
        pending = null; pendingDelay = null; pendingCtrlAt = 0;
        requests = {};
        unpublishIfTemporary();
        releaseHost();
        if (listener) Core.app.removeListener(listener);
        Runtime.disposeScene(uiScene);
        buttons = [];
        controls = [];
        swatches = [];
        colorWheels = [];
        speakerScreenScrollPane = null;
        speakerTargetField = null;
        followScrollPane = null;
        followDistLabels = [];
        followStatusLabel = null;
        followStatusDotBox = null;
        followCountLabel = null;
        rhythmPanes = null;
        rhythmOverride = null;
        followModeClearUntil = 0;
    }

    Runtime.withScene(uiScene, run(function () {
        root.setSize(WIDTH, HEIGHT);
        root.setTransform(true);
        root.touchable = Touchable.enabled;
        boxSurface(root, 0, 0, WIDTH, HEIGHT, D_SHELL);

        grip = add(root, new Group(), 0, 0, WIDTH, HEIGHT);
        grip.touchable = Touchable.enabled;

        boxSurface(root, 16, 780, WIDTH - 32, 48, D_PANEL);
        titleLabel = text(root, isRemote ? (ownerName + " · 控台 #" + displayNum) : "MonoKit 控台", 32, 790, 188, 28, isRemote ? 1.06 : 1.22, C.ink);

        boxSurface(root, 228, 792, 92, 24, D.box(C.card, C.hairline, 1, 12));
        statusDotBox = D.solid(C.off, 4);
        boxSurface(root, 238, 800, 8, 8, statusDotBox);
        statusBadge = text(root, "未连接", 250, 794, 64, 20, 0.78, C.secondary, Align.left);

        boxSurface(root, 332, 788, 304, 32, D.box(C.card, C.hairline, 1, 8));
        text(root, "错峰延迟", 344, 794, 68, 20, 0.80, C.secondary);
        delaySlider = add(root, new Slider(0, 40, 1, false, SLIDER_STYLE), 416, 794, 152, 20);
        delaySlider.setRound(false);
        delayOut = text(root, "0 tick", 572, 794, 54, 20, 0.80, C.ink, Align.right);
        delaySlider.changed(run(function () {
            if (refreshing) return;
            let v = Math.round(Number(delaySlider.getValue()));
            if (!isFinite(v)) return;
            delayOut.setText(v + " tick");
            queueGroupDelay(state.kind, v);
        }));

        if (isRemote) {
            boxSurface(root, 1136, 792, 108, 24, D.box(C.card, C.strongBorder, 1, 12));
            text(root, "共享控台", 1136, 794, 108, 20, 0.78, C.secondary, Align.center);
            button(root, "", 1252, 788, 40, 32, toggleLock, {
                bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                textColor: C.ink, activeText: C.darkInk, radius: 8, padlock: true,
                active: function () { return !!state.locked; }
            });
        } else {
            switcherGroup.touchable = Touchable.childrenOnly;
            add(root, switcherGroup, 648, 788, 300, 32);

            connBtn = button(root, "连接", 956, 788, 82, 32, function () {
                saveScrolls();
                state.showConnection = !state.showConnection;
                rebuild = true;
            }, {
                bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                textColor: C.ink, activeText: C.darkInk, radius: 8, fontScale: 0.84,
                active: function () { return state.showConnection; }
            });
            hostButton = button(root, "放到世界", 1046, 788, 104, 32, function () {
                mount(state.host === "world" ? "screen" : "world");
            }, { bg: C.raised, activeBg: C.white, border: C.hairline, radius: 8, fontScale: 0.84 });
            button(root, "关闭", 1158, 788, 86, 32, function () {
                if (Number(monoHost.count()) > 1) monoHost.closeInstance(instanceId);
                else toggle();
            }, {
                bg: C.raised, activeBg: C.off, border: C.hairline, hoverBorder: C.strongBorder, radius: 8, fontScale: 0.84
            });
            button(root, "", 1252, 788, 40, 32, toggleLock, {
                bg: C.raised, activeBg: C.white, border: C.hairline, activeBorder: C.whiteBorder,
                textColor: C.ink, activeText: C.darkInk, radius: 8, padlock: true,
                active: function () { return !!state.locked; }
            });
        }

        body.touchable = Touchable.childrenOnly;
        add(root, body, 0, 0, WIDTH, 780);

        noticeLabel = text(root, "", 24, 8, 680, 20, 0.80, C.muted);
        renderLabel = text(root, "", 720, 8, isRemote ? 572 : 492, 20, 0.78, C.muted, Align.right);
        if (!isRemote) {
            boxSurface(root, 1228, 8, 22, 20, D_KEYCAP);
            text(root, "G", 1228, 9, 22, 18, 0.76, C.ink, Align.center);
            text(root, "收起", 1254, 8, 42, 20, 0.78, C.muted, Align.left);
            root.addListener(D.rootInputListener(root, run(function () { monoHost.toggle(); })));
        }
    }));

    listener = Packages.org.mozilla.javascript.Context.jsToJava({
        update: update, dispose: dispose, init: function () {}, resize: function () {},
        pause: function () {}, resume: function () {}, exit: function () {}, fileDropped: function () {}
    }, Packages.arc.ApplicationListener);
    Core.app.addListener(listener);
    isConnected = String(monoBridge.status()) === "connected";
    let initBridgeKey = String(monoBridge.authKey() || "");
    if (initBridgeKey) state.authKey = initBridgeKey;
    state.showConnection = false;
        let initPose = null;
    let rawInit = String(monoHost.pullRemoteState());
    if (rawInit) {
        initPose = JSON.parse(rawInit);
        applySharedData(initPose, true);
    }
    if (!isRemote && !state.stageId) {
        let memStage = String(monoHost.rememberedStageId() || "");
        if (memStage) state.stageId = memStage;
    }
    renderPage();
    syncHostBar();
    if (isRemote) {
        mount("world", initPose, false, true);
    } else {
        let initHost = String(monoHost.initialHost());
        if (initHost === "world" && !initPose && !W.playerPose()) initHost = "screen";
        mount(initHost, initPose, false, !!initPose);
        autoConnect(false);
    }
    return {
        show: show,
        hide: hide,
        toggle: toggle,
        dispose: dispose,
        republish: republish,
        applySharedUpdate: applySharedUpdate,
        mountSharedWorld: mountSharedWorld
    };
})();
}
