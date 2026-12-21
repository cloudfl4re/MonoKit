package dev.cloudfl4re.monokit.network;

import dev.cloudfl4re.monokit.model.EffectSpec;
import dev.cloudfl4re.monokit.model.LightingState;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class UdpCodec {
    public static final int MAX_PACKET = 1200;
    public static final byte HELLO = 1;
    public static final byte ACK = 2;
    public static final byte STATE = 3;
    public static final byte HELLO_EXT = 4;
    public static final int RECORDS_PER_PACKET = 14;
    public static final int EXT_RECORDS_PER_PACKET = 10;
    public static final int BRIDGE_RECORDS_PER_PACKET = 96;
    private static final int V1_RECORD_SIZE = 81;
    private static final int EXT_RECORD_SIZE = 106;
    private static final byte VERSION = 1;
    private static final int MAGIC = 0x4d4b4d43;
    private static final int HEADER = 38;
    private static final int TAG = 16;

    private UdpCodec() {}

    public static UUID session(byte[] packet) {
        if (packet.length < HEADER + TAG || packet.length > MAX_PACKET) return null;
        ByteBuffer buffer = ByteBuffer.wrap(packet);
        if (buffer.getInt() != MAGIC || buffer.get() != VERSION) return null;
        buffer.get();
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    public static byte[] encode(byte type, UUID session, long sequence, long time, byte[] payload, byte[] key) {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER + payload.length + TAG);
        if (buffer.capacity() > MAX_PACKET) throw new IllegalArgumentException("packet size");
        buffer.putInt(MAGIC).put(VERSION).put(type).putLong(session.getMostSignificantBits())
                .putLong(session.getLeastSignificantBits()).putLong(sequence).putLong(time).put(payload);
        byte[] signature = sign(buffer.array(), buffer.position(), key);
        buffer.put(signature, 0, TAG);
        return buffer.array();
    }

    public static Packet decode(byte[] bytes, byte[] key) {
        UUID session = session(bytes);
        if (session == null) return null;
        int end = bytes.length - TAG;
        if (!MessageDigest.isEqual(Arrays.copyOf(sign(bytes, end, key), TAG), Arrays.copyOfRange(bytes, end, bytes.length))) return null;
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.position(5);
        byte type = buffer.get();
        buffer.position(22);
        long sequence = buffer.getLong();
        long time = buffer.getLong();
        return new Packet(type, session, sequence, time, Arrays.copyOfRange(bytes, HEADER, end));
    }

    private static byte[] sign(byte[] bytes, int length, byte[] key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            mac.update(bytes, 0, length);
            return mac.doFinal();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static byte[] states(List<RenderUpdate> updates) {
        ByteBuffer buffer = ByteBuffer.allocate(2 + updates.size() * V1_RECORD_SIZE);
        buffer.putShort((short) updates.size());
        for (RenderUpdate update : updates) {
            LightingState state = update.state();
            EffectSpec effect = state.effect();
            byte brightness = (effect.strobe() || effect.holdStrobe()) ? (byte) 1
                    : (effect.breathe() ? (byte) 2 : (effect.flow() ? (byte) 3 : (byte) 0));
            byte flags = (byte) (("HSV_GRADIENT".equals(effect.colorMode()) ? 1 : 0)
                    | (!"STATIC".equals(effect.movement()) ? 2 : 0));
            float period = effect.breathe()
                    ? (float) Math.clamp(effect.breathePeriod(), 0.3, 20.0)
                    : (effect.freq() > 1e-4
                            ? (float) Math.clamp((2.0 * Math.PI) / (effect.freq() * 20.0), 0.2, 60.0)
                            : 4.0f);
            float frequency = (float) Math.clamp(10.0 / Math.max(1, effect.holdStrobe() ? 1 : effect.strobeTicks()), 0.1, 20.0);
            float panAmp = ("SWING_YAW".equals(effect.movement()) || "ROTATE".equals(effect.movement()))
                    ? (float) Math.clamp(effect.amplitude(), 0, 180) : 0f;
            float tiltAmp = ("SWING_PITCH".equals(effect.movement()) || "ROTATE".equals(effect.movement()))
                    ? (float) Math.clamp(effect.amplitude(), 0, 90) : 0f;
            float phase = (float) Math.clamp(((effect.phase() % 360.0) + 360.0) % 360.0 / 360.0, 0, 1);
            int chaseCount = Math.clamp(Math.max(1, effect.carouselCount()), 1, 4096);
            buffer.putLong(update.id().getMostSignificantBits()).putLong(update.id().getLeastSignificantBits());
            buffer.putLong(state.revision());
            buffer.put((byte) ((state.enabled() || effect.holdStrobe()) ? 1 : 0));
            buffer.putInt(state.color());
            double intensity = effect.holdStrobe() && state.intensity() <= 0.001 ? 1.0 : state.intensity();
            buffer.putFloat((float) Math.clamp(intensity, 0, 1));
            buffer.putFloat((float) Math.clamp(state.pan(), -180, 180));
            buffer.putFloat((float) Math.clamp(state.tilt(), -90, 90));
            buffer.putFloat((float) Math.clamp(state.angle(), 0.1, 90));
            buffer.putFloat((float) Math.clamp(state.length(), 1, 64));
            buffer.put(brightness).put(flags);
            buffer.putFloat(period).putFloat(frequency).putFloat(panAmp).putFloat(tiltAmp).putFloat(phase);
            buffer.putShort((short) chaseCount);
            buffer.putLong(effect.startTime());
        }
        return buffer.array();
    }

    public static byte[] statesExt(List<RenderUpdate> updates) {
        ByteBuffer buffer = ByteBuffer.allocate(2 + updates.size() * EXT_RECORD_SIZE);
        buffer.putShort((short) updates.size());
        for (RenderUpdate update : updates) {
            LightingState state = update.state();
            EffectSpec effect = state.effect();
            int movBits = switch (effect.movement()) {
                case "SWING_YAW" -> 1;
                case "SWING_PITCH" -> 2;
                case "ROTATE" -> 3;
                default -> 0;
            };
            int flags = (state.enabled() ? 1 : 0)
                    | (state.laserSheet() ? 2 : 0)
                    | (effect.strobe() ? 4 : 0)
                    | (effect.holdStrobe() ? 8 : 0)
                    | ("HSV_GRADIENT".equals(effect.colorMode()) ? 16 : 0)
                    | (movBits << 5)
                    | (effect.breathe() ? 128 : 0);
            int breatheTenths = Math.clamp((int) Math.round(effect.breathePeriod() * 10.0), 3, 200);
            int flowDirBits = switch (effect.flowDirection() == null ? "FORWARD" : effect.flowDirection()) {
                case "REVERSE" -> 1;
                case "CENTER_OUT" -> 2;
                case "CENTER_IN" -> 3;
                default -> 0;
            };
            int flowSpeedTenths = Math.clamp((int) Math.round(effect.flowSpeed() * 10.0), 5, 200);
            int flowWidthQuarters = Math.clamp((int) Math.round(effect.flowWidth() * 4.0), 4, 48);
            int flowGapQuarters = Math.clamp((int) Math.round(effect.flowGap() * 4.0), 2, 48);
            int flowCount = Math.clamp(effect.flowCount(), 0, 2047);
            int flowSlot = flowCount > 0 ? Math.clamp(effect.flowSlot(), 0, flowCount - 1) : 0;
            long packedStart = ((long) breatheTenths << 56)
                    | (effect.flow() ? (1L << 55) : 0L)
                    | ((long) flowDirBits << 53)
                    | ((long) flowSpeedTenths << 45)
                    | ((long) flowWidthQuarters << 39)
                    | ((long) flowGapQuarters << 33)
                    | ((long) flowSlot << 22)
                    | ((long) flowCount << 11)
                    | (effect.instantSwitch() ? (1L << 10) : 0L)
                    | (effect.streamSmooth() ? (1L << 9) : 0L);
            buffer.putLong(update.id().getMostSignificantBits()).putLong(update.id().getLeastSignificantBits());
            buffer.putLong(state.revision());
            buffer.put((byte) flags);
            buffer.putInt(state.color());
            buffer.putFloat((float) state.intensity()).putFloat((float) state.pan()).putFloat((float) state.tilt())
                    .putFloat((float) state.angle()).putFloat((float) state.length());
            buffer.put((byte) Math.clamp(state.beamCount(), 1, 32));
            buffer.putFloat((float) state.fanAngle()).putFloat((float) state.fanRoll()).putFloat((float) state.thickness());
            buffer.putFloat((float) effect.amplitude()).putFloat((float) effect.freq()).putFloat((float) effect.rotateSpeed())
                    .putFloat((float) effect.hsvSpeed()).putFloat((float) effect.phase())
                    .putFloat((float) effect.saturation()).putFloat((float) effect.value());
            buffer.put((byte) Math.clamp(effect.strobeTicks(), 1, 100));
            buffer.put((byte) Math.clamp(effect.carouselTicks(), 1, 100));
            buffer.putShort((short) Math.clamp(effect.delayTicks(), 0, 32000));
            buffer.putShort((short) Math.clamp(effect.carouselSlot(), 0, 32000));
            buffer.putShort((short) Math.clamp(effect.carouselCount(), 0, 32000));
            buffer.putLong(packedStart);
        }
        return buffer.array();
    }

    public static boolean isExtendedPayload(byte[] payload) {
        if (payload.length < 2) return false;
        int count = Short.toUnsignedInt(ByteBuffer.wrap(payload).getShort());
        return count > 0 && count <= EXT_RECORDS_PER_PACKET && payload.length == 2 + EXT_RECORD_SIZE * count;
    }

    public static List<RenderUpdate> readStates(byte[] payload) {
        if (payload.length < 2) return List.of();
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        int count = Short.toUnsignedInt(buffer.getShort());
        if (count == 0) return List.of();
        if (count <= EXT_RECORDS_PER_PACKET && payload.length == 2 + EXT_RECORD_SIZE * count) {
            return readExtended(buffer, count);
        }
        if (count <= RECORDS_PER_PACKET && payload.length == 2 + V1_RECORD_SIZE * count) {
            return readV1(buffer, count);
        }
        return List.of();
    }

    public static List<RenderUpdate> readStatesExt(byte[] payload) {
        if (payload == null || payload.length < 2) return List.of();
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        int count = Short.toUnsignedInt(buffer.getShort());
        if (count <= 0 || count > BRIDGE_RECORDS_PER_PACKET || payload.length != 2 + EXT_RECORD_SIZE * count) {
            return List.of();
        }
        return readExtended(buffer, count);
    }

    private static List<RenderUpdate> readV1(ByteBuffer buffer, int count) {
        var updates = new ArrayList<RenderUpdate>(count);
        for (int index = 0; index < count; index++) {
            UUID id = new UUID(buffer.getLong(), buffer.getLong());
            long revision = buffer.getLong();
            boolean enabled = buffer.get() != 0;
            int color = buffer.getInt();
            float intensity = buffer.getFloat(), pan = buffer.getFloat(), tilt = buffer.getFloat();
            float angle = buffer.getFloat(), length = buffer.getFloat();
            int brightness = buffer.get(), flags = buffer.get();
            float period = buffer.getFloat(), frequency = buffer.getFloat(), panAmplitude = buffer.getFloat();
            float tiltAmplitude = buffer.getFloat(), phase = buffer.getFloat();
            int chaseCount = Short.toUnsignedInt(buffer.getShort());
            long start = buffer.getLong();
            if (!(intensity >= 0 && intensity <= 1 && pan >= -180 && pan <= 180 && tilt >= -90 && tilt <= 90
                    && angle >= 0.1 && angle <= 90 && length >= 1 && length <= 64 && period >= 0.2 && period <= 60
                    && frequency >= 0.1 && frequency <= 20 && panAmplitude >= 0 && panAmplitude <= 180
                    && tiltAmplitude >= 0 && tiltAmplitude <= 90 && phase >= 0 && phase <= 1
                    && chaseCount >= 1 && chaseCount <= 4096)) {
                return List.of();
            }
            boolean rainbow = (flags & 1) != 0;
            boolean swing = (flags & 2) != 0;
            boolean strobe = brightness == 1;
            boolean breathe = brightness == 2;
            double breathePeriod = breathe ? Math.clamp(period, 0.3, 20.0) : 3.0;
            String movement = !swing ? "STATIC" : (panAmplitude >= tiltAmplitude ? "SWING_YAW" : "SWING_PITCH");
            double amp = "SWING_PITCH".equals(movement) ? tiltAmplitude : panAmplitude;
            double freq = Math.clamp((2.0 * Math.PI) / (Math.max(0.2, period) * 20.0), 0.0, 6.283);
            int strobeTicks = Math.clamp((int) Math.round(10.0 / Math.max(0.1, frequency)), 1, 100);
            var effect = new EffectSpec(movement, amp, freq, 4.0,
                    rainbow ? "HSV_GRADIENT" : "MANUAL", 3.0, phase * 360.0, 1.0, 1.0,
                    strobe, strobeTicks, false, breathe, breathePeriod,
                    brightness == 3, "FORWARD", 4.0, 3.0, 2.0, 0, 0,
                    0, 0, 0, 5, false, start);
            updates.add(new RenderUpdate(id, new LightingState(enabled, color, intensity, pan, tilt, angle, length,
                    7, 60.0, 0.0, 0.0625, false, effect, revision)));
        }
        return List.copyOf(updates);
    }

    private static List<RenderUpdate> readExtended(ByteBuffer buffer, int count) {
        var updates = new ArrayList<RenderUpdate>(count);
        for (int index = 0; index < count; index++) {
            UUID id = new UUID(buffer.getLong(), buffer.getLong());
            long revision = buffer.getLong();
            int flags = Byte.toUnsignedInt(buffer.get());
            boolean enabled = (flags & 1) != 0;
            boolean laserSheet = (flags & 2) != 0;
            boolean strobe = (flags & 4) != 0;
            boolean holdStrobe = (flags & 8) != 0;
            boolean breathe = (flags & 128) != 0;
            String colorMode = (flags & 16) != 0 ? "HSV_GRADIENT" : "MANUAL";
            String movement = switch ((flags >> 5) & 3) {
                case 1 -> "SWING_YAW";
                case 2 -> "SWING_PITCH";
                case 3 -> "ROTATE";
                default -> "STATIC";
            };
            int color = buffer.getInt();
            float intensity = buffer.getFloat(), pan = buffer.getFloat(), tilt = buffer.getFloat();
            float angle = buffer.getFloat(), length = buffer.getFloat();
            int beamCount = Byte.toUnsignedInt(buffer.get());
            float fanAngle = buffer.getFloat(), fanRoll = buffer.getFloat(), thickness = buffer.getFloat();
            float amplitude = buffer.getFloat(), freq = buffer.getFloat(), rotateSpeed = buffer.getFloat();
            float hsvSpeed = buffer.getFloat(), phase = buffer.getFloat(), saturation = buffer.getFloat(), value = buffer.getFloat();
            int strobeTicks = Byte.toUnsignedInt(buffer.get());
            int carouselTicks = Byte.toUnsignedInt(buffer.get());
            int delayTicks = Short.toUnsignedInt(buffer.getShort());
            int carouselSlot = Short.toUnsignedInt(buffer.getShort());
            int carouselCount = Short.toUnsignedInt(buffer.getShort());
            long packedStart = buffer.getLong();
            int breatheTenths = (int) ((packedStart >>> 56) & 0xFFL);
            double breathePeriod = breatheTenths >= 3 && breatheTenths <= 200 ? breatheTenths / 10.0 : 3.0;
            boolean flow = ((packedStart >>> 55) & 1L) != 0;
            int flowDirBits = (int) ((packedStart >>> 53) & 3L);
            String flowDirection = switch (flowDirBits) {
                case 1 -> "REVERSE";
                case 2 -> "CENTER_OUT";
                case 3 -> "CENTER_IN";
                default -> "FORWARD";
            };
            int flowSpeedTenths = (int) ((packedStart >>> 45) & 0xFFL);
            double flowSpeed = flowSpeedTenths >= 5 && flowSpeedTenths <= 200 ? flowSpeedTenths / 10.0 : 4.0;
            int flowWidthQuarters = (int) ((packedStart >>> 39) & 0x3FL);
            double flowWidth = flowWidthQuarters >= 4 && flowWidthQuarters <= 48 ? flowWidthQuarters / 4.0 : 3.0;
            int flowGapQuarters = (int) ((packedStart >>> 33) & 0x3FL);
            double flowGap = flowGapQuarters >= 2 && flowGapQuarters <= 48 ? flowGapQuarters / 4.0 : 2.0;
            int flowSlot = flow ? (int) ((packedStart >>> 22) & 0x7FFL) : 0;
            int flowCount = flow ? (int) ((packedStart >>> 11) & 0x7FFL) : 0;
            boolean instantSwitch = ((packedStart >>> 10) & 1L) != 0;
            boolean streamSmooth = ((packedStart >>> 9) & 1L) != 0;
            long start = 0L;
            if (!(intensity >= 0 && intensity <= 1 && pan >= -180 && pan <= 180 && tilt >= -90 && tilt <= 90
                    && angle >= 0.1 && angle <= 90 && length >= 0.5 && length <= 128
                    && beamCount >= 1 && beamCount <= 32 && fanAngle >= 0 && fanAngle <= 180
                    && fanRoll >= -360 && fanRoll <= 360 && thickness >= 0.005 && thickness <= 2.0
                    && amplitude >= 0 && amplitude <= 180 && freq >= 0 && freq <= 6.284
                    && rotateSpeed >= -45 && rotateSpeed <= 45 && hsvSpeed >= 0 && hsvSpeed <= 60
                    && phase >= 0 && phase <= 360 && saturation >= 0 && saturation <= 1 && value >= 0 && value <= 1
                    && strobeTicks >= 1 && strobeTicks <= 100 && carouselTicks >= 1 && carouselTicks <= 100)) {
                return List.of();
            }
            var effect = new EffectSpec(movement, amplitude, freq, rotateSpeed, colorMode, hsvSpeed, phase,
                    saturation, value, strobe, strobeTicks, holdStrobe, breathe, breathePeriod,
                    flow, flowDirection, flowSpeed, flowWidth, flowGap, flowSlot, flowCount,
                    delayTicks, carouselSlot, carouselCount, carouselTicks, instantSwitch, streamSmooth, start);
            updates.add(new RenderUpdate(id, new LightingState(enabled, color, intensity, pan, tilt, angle, length,
                    beamCount, fanAngle, fanRoll, thickness, laserSheet, effect, revision)));
        }
        return List.copyOf(updates);
    }

    public record Packet(byte type, UUID session, long sequence, long time, byte[] payload) {}
}
