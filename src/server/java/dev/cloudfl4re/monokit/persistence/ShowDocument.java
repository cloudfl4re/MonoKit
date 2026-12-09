package dev.cloudfl4re.monokit.persistence;

import dev.cloudfl4re.monokit.model.ControllerState;
import dev.cloudfl4re.monokit.model.FixtureGroup;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.HandheldMicRecord;
import dev.cloudfl4re.monokit.model.Scene;
import dev.cloudfl4re.monokit.model.Stage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ShowDocument {
    public int version = 1;
    public List<FixtureRecord> fixtures = new ArrayList<>();
    public List<FixtureGroup> groups = new ArrayList<>();
    public List<Scene> scenes = new ArrayList<>();
    public Map<String, ControllerState> controllers = new LinkedHashMap<>();
    public List<Stage> stages = new ArrayList<>();
    public Map<String, Map<String, ControllerState>> stageControllers = new LinkedHashMap<>();
    public List<HandheldMicRecord> handheldMics = new ArrayList<>();
}
