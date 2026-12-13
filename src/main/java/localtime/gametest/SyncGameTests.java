package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.EffectiveTick;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import localtime.net.FieldReply;
import localtime.net.FieldRequest;
import localtime.net.FieldRequests;
import localtime.net.FieldStates;
import localtime.net.FieldSync;
import localtime.net.Payloads;
import localtime.net.RejectionReason;
import localtime.net.ServerSettings;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for the server side of the protocol: {@link FieldRequests#handle} (the reply as a value), the
 * {@link FieldManager} change notification that drives {@link FieldSync}, and the payload codecs through a real
 * {@link FriendlyByteBuf}.
 *
 * <p>Mock players have no negotiated connection, so nothing is actually sent to them ({@link FieldSync#send} skips
 * them); these tests check the decisions and the messages as values. Operators are made through the real
 * {@link PlayerList} ops list, as in {@code FieldGameTests}, and every fixture removes its players, ops entries and
 * listener when the test passes, fails or times out.
 *
 * <p>Every test has its own batch, so no two tests share the overworld at the same time.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class SyncGameTests {
    private static final int FAST = 16; // 4x, a default preset
    private static final int FASTER = 32; // 8x, a default preset
    private static final int NORMAL = 4;

    private SyncGameTests() {
    }

    @GameTest(template = "empty", batch = "localtime_sync_on")
    public static void authorisedRequestActivatesAndReportsTheEffectiveTick(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        long[] effective = new long[1];
        fx.step(() -> {
            int now = fx.server.getTickCount();
            FieldReply reply = FieldRequests.handle(owner, FieldRequest.on(FAST, 1));
            helper.assertValueEqual(reply.reason(), RejectionReason.NONE, "reason");
            helper.assertValueEqual(reply.sequence(), 1, "echoed sequence");
            helper.assertTrue(reply.active(), "reply should report the field active");
            helper.assertValueEqual(reply.rateQuarters(), FAST, "applied rate");
            helper.assertValueEqual(reply.effectiveTick(), now + 1L, "effective tick (handled after this tick's snapshot)");
            helper.assertValueEqual(fx.manager.activeField(owner.getUUID()).rateQuarters(), FAST, "registry rate");
            helper.assertTrue(fx.governing(owner) == null, "this tick's index must not include the new field yet");
            helper.assertValueEqual(fx.changes, List.of(fx.dimension()), "change notifications");
            effective[0] = reply.effectiveTick();
        }).run();
        fx.expectFirstTickWith(helper.startSequence(), owner, FAST, effective);
    }

    @GameTest(template = "empty", batch = "localtime_sync_unauthorised")
    public static void unauthorisedRequestIsRejectedAndChangesNothing(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer stranger = fx.player(false);
        fx.step(() -> {
            helper.assertTrue(ServerConfig.REQUIRE_OPERATOR.get(), "test expects requireOperator = true");
            FieldReply reply = FieldRequests.handle(stranger, FieldRequest.on(FAST, 1));
            helper.assertValueEqual(reply.reason(), RejectionReason.NOT_AUTHORISED, "reason");
            helper.assertFalse(reply.active(), "reply should report no field");
            helper.assertValueEqual(reply.rateQuarters(), 0, "rate of no field");
            helper.assertTrue(fx.manager.activeField(stranger.getUUID()) == null, "no field registered");
            helper.assertValueEqual(fx.changes, List.of(), "no change notification");
            // Turning off is always allowed, even with nothing to turn off.
            FieldReply off = FieldRequests.handle(stranger, FieldRequest.off(2));
            helper.assertValueEqual(off.reason(), RejectionReason.NONE, "off reason");
            helper.assertFalse(off.active(), "still no field");
            helper.assertValueEqual(fx.changes, List.of(), "still no change notification");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_unusable")
    public static void unusableRateIsRejected(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.step(() -> {
            for (int rate : new int[] {12, NORMAL, 64, 2048}) {
                FieldReply reply = FieldRequests.handle(owner, FieldRequest.on(rate, fx.nextSequence()));
                helper.assertValueEqual(reply.reason(), RejectionReason.RATE_NOT_USABLE, "reason for rate " + rate);
                helper.assertFalse(reply.active(), "no field after rate " + rate);
            }
            helper.assertValueEqual(fx.changes, List.of(), "rejections change nothing");
            helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, fx.nextSequence())).reason(),
                    RejectionReason.NONE, "usable rate");
            FieldReply rejectedChange = FieldRequests.handle(owner, FieldRequest.on(12, fx.nextSequence()));
            helper.assertValueEqual(rejectedChange.reason(), RejectionReason.RATE_NOT_USABLE, "rejected rate change");
            helper.assertTrue(rejectedChange.active(), "the field stays on");
            helper.assertValueEqual(rejectedChange.rateQuarters(), FAST, "at its old rate");
            helper.assertValueEqual(fx.manager.activeField(owner.getUUID()).rateQuarters(), FAST, "registry rate");
            helper.assertValueEqual(fx.changes.size(), 1, "only the activation notified");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_full")
    public static void requestBeyondTheDimensionLimitIsRejected(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        int limit = ServerConfig.maxFieldsPerDimension();
        helper.assertTrue(limit >= 1 && limit <= 16, "test expects a small maxFieldsPerDimension, got " + limit);
        List<ServerPlayer> owners = new ArrayList<>();
        for (int i = 0; i <= limit; i++) {
            owners.add(fx.player(true));
        }
        fx.step(() -> {
            for (int i = 0; i < limit; i++) {
                helper.assertValueEqual(FieldRequests.handle(owners.get(i), FieldRequest.on(FAST, 1)).reason(),
                        RejectionReason.NONE, "activation " + i);
            }
            FieldReply excess = FieldRequests.handle(owners.get(limit), FieldRequest.on(FAST, 1));
            helper.assertValueEqual(excess.reason(), RejectionReason.DIMENSION_FULL, "reason beyond the limit");
            helper.assertFalse(excess.active(), "no field beyond the limit");
            helper.assertValueEqual(fx.changes.size(), limit, "one notification per accepted activation");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_stale")
    public static void staleSequenceIsRejectedWithoutChangingAnything(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        UUID id = owner.getUUID();
        fx.step(() -> {
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.empty(), "no sequence yet");
            helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, 5)).reason(),
                    RejectionReason.NONE, "first request");
            for (int stale : new int[] {5, 4, Integer.MIN_VALUE + 5}) {
                FieldReply reply = FieldRequests.handle(owner, FieldRequest.off(stale));
                helper.assertValueEqual(reply.reason(), RejectionReason.STALE, "reason for sequence " + stale);
                helper.assertValueEqual(reply.sequence(), stale, "echoed sequence");
                helper.assertTrue(reply.active(), "the field is untouched by a stale off");
                helper.assertValueEqual(reply.rateQuarters(), FAST, "reported rate");
            }
            FieldReply staleOn = FieldRequests.handle(owner, FieldRequest.on(FASTER, 3));
            helper.assertValueEqual(staleOn.reason(), RejectionReason.STALE, "stale rate change");
            helper.assertValueEqual(fx.manager.activeField(id).rateQuarters(), FAST, "rate unchanged");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.of(5), "last accepted");
            helper.assertValueEqual(fx.changes.size(), 1, "stale requests notify nothing");

            FieldReply off = FieldRequests.handle(owner, FieldRequest.off(6));
            helper.assertValueEqual(off.reason(), RejectionReason.NONE, "newer off");
            helper.assertFalse(off.active(), "field off");

            fx.server.getPlayerList().remove(owner); // disconnect
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.empty(),
                    "sequence state is forgotten on disconnect");

            // Late requests from the removed player object (queued before the removal, run after it): dropped.
            int changesBefore = fx.changes.size();
            helper.assertFalse(FieldRequests.isLiveSession(owner), "the removed player is no live session");
            FieldReply lateOn = FieldRequests.handle(owner, FieldRequest.on(FAST, 7));
            helper.assertTrue(lateOn == null, "no reply to a late on");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.empty(),
                    "a late on records no sequence");
            helper.assertTrue(fx.manager.activeField(id) == null, "a late on creates no field");
            FieldReply lateOff = FieldRequests.handle(owner, FieldRequest.off(8));
            helper.assertTrue(lateOff == null, "no reply to a late off");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.empty(),
                    "a late off records no sequence");
            helper.assertTrue(fx.manager.activeField(id) == null, "still no field");
            helper.assertValueEqual(fx.changes.size(), changesBefore, "late requests notify nothing");

            // A fresh session for the same UUID starts again at sequence 1; the old object stays dead.
            ServerPlayer again = fx.reconnect(owner.getGameProfile(), true);
            helper.assertTrue(again != owner && again.getUUID().equals(id), "a new player object for the same UUID");
            FieldReply first = FieldRequests.handle(again, FieldRequest.on(FAST, 1));
            helper.assertValueEqual(first.reason(), RejectionReason.NONE, "the new session's sequence 1 is accepted");
            helper.assertTrue(first.active(), "and activates");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.of(1), "sequence of the new session");
            helper.assertTrue(FieldRequests.handle(owner, FieldRequest.off(9)) == null,
                    "the old object is still dropped while the new session is live");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(id), OptionalInt.of(1), "unchanged by the old object");
            helper.assertTrue(fx.manager.activeField(id) != null, "the new session's field is untouched");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_dead_owner")
    public static void deadOwnerCannotTakeTheLastSlot(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        int limit = ServerConfig.maxFieldsPerDimension();
        helper.assertTrue(limit >= 1 && limit <= 16, "test expects a small maxFieldsPerDimension, got " + limit);
        List<ServerPlayer> fillers = new ArrayList<>();
        for (int i = 0; i < limit - 1; i++) {
            fillers.add(fx.player(true));
        }
        ServerPlayer dead = fx.player(true);
        ServerPlayer living = fx.player(true);
        ResourceKey<Level> dim = fx.dimension();
        fx.step(() -> {
            for (ServerPlayer p : fillers) {
                helper.assertValueEqual(FieldRequests.handle(p, FieldRequest.on(FAST, 1)).reason(), RejectionReason.NONE,
                        "filler activation");
            }
            dead.kill();
            helper.assertFalse(dead.isAlive(), "the owner should be dead");
            helper.assertTrue(dead.isDeadOrDying(), "and dying");
            helper.assertTrue(FieldRequests.isLiveSession(dead), "a dead player is still connected");
            int changesBefore = fx.changes.size();

            // Both requests arrive before the same snapshot, the dead owner's first, with one slot left.
            FieldReply deadOn = FieldRequests.handle(dead, FieldRequest.on(FAST, 1));
            helper.assertValueEqual(deadOn.reason(), RejectionReason.NOT_ALIVE, "dead owner's reason");
            helper.assertFalse(deadOn.active(), "no field for the dead owner");
            helper.assertValueEqual(deadOn.rateQuarters(), 0, "no rate");
            helper.assertTrue(fx.manager.activeField(dead.getUUID()) == null, "the dead owner takes no slot");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(dead.getUUID()), OptionalInt.of(1),
                    "the rejected request consumed its sequence");
            helper.assertValueEqual(fx.changes.size(), changesBefore, "a rejection notifies nothing");

            FieldReply livingOn = FieldRequests.handle(living, FieldRequest.on(FAST, 1));
            helper.assertValueEqual(livingOn.reason(), RejectionReason.NONE, "living player's reason");
            helper.assertTrue(livingOn.active(), "the living player gets the last slot");
            helper.assertValueEqual(fx.changes, appended(fx.changes.subList(0, changesBefore), dim),
                    "exactly one notification, for the living player's activation");

            // A fresh off from the dead owner is still accepted.
            FieldReply deadOff = FieldRequests.handle(dead, FieldRequest.off(2));
            helper.assertValueEqual(deadOff.reason(), RejectionReason.NONE, "off from a dead owner");
            helper.assertFalse(deadOff.active(), "still no field");
            helper.assertValueEqual(FieldRequests.lastAcceptedSequence(dead.getUUID()), OptionalInt.of(2), "off sequence");
            helper.assertValueEqual(fx.changes.size(), changesBefore + 1, "an off with nothing to turn off notifies nothing");
        }).run();
        int expectedChanges = limit; // limit - 1 fillers and the living player
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(fx.governing(living) != null, "waiting for the next snapshot"))
                .thenExecute(fx.step(() -> {
                    List<UUID> owners = new ArrayList<>();
                    for (var active : fx.manager.activeIn(dim)) {
                        owners.add(active.owner());
                    }
                    List<UUID> expected = new ArrayList<>();
                    for (ServerPlayer p : fillers) {
                        expected.add(p.getUUID());
                    }
                    expected.add(living.getUUID());
                    helper.assertValueEqual(owners, expected, "registry after the snapshot: fillers and the living player");
                    helper.assertValueEqual(fx.changes.size(), expectedChanges, "the snapshot dropped nothing");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    private static List<ResourceKey<Level>> appended(List<ResourceKey<Level>> list, ResourceKey<Level> last) {
        List<ResourceKey<Level>> out = new ArrayList<>(list);
        out.add(last);
        return out;
    }

    @GameTest(template = "empty", batch = "localtime_sync_off_deopped")
    public static void offWorksForAPlayerWhoLostAuthority(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.step(() -> {
            helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, 1)).reason(),
                    RejectionReason.NONE, "activation");
            fx.server.getPlayerList().deop(owner.getGameProfile());
            helper.assertFalse(fx.manager.isAuthorised(owner), "owner should have lost authority");
            helper.assertTrue(fx.manager.activeField(owner.getUUID()) != null, "field still registered");
            FieldReply off = FieldRequests.handle(owner, FieldRequest.off(2));
            helper.assertValueEqual(off.reason(), RejectionReason.NONE, "off reason");
            helper.assertFalse(off.active(), "field off");
            helper.assertValueEqual(off.rateQuarters(), 0, "no rate");
            helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null, "registry cleared");
            FieldReply on = FieldRequests.handle(owner, FieldRequest.on(FAST, 3));
            helper.assertValueEqual(on.reason(), RejectionReason.NOT_AUTHORISED, "re-activation without authority");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_rate_change")
    public static void rateChangeWhileActiveTakesEffectAtTheNextTick(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        long[] effective = new long[1];
        fx.step(() -> helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, 1)).reason(),
                RejectionReason.NONE, "activation")).run();
        GameTestSequence sequence = helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(fx.governing(owner) != null, "waiting for the field"))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(fx.governing(owner).rateQuarters(), FAST, "rate before the change");
                    int now = fx.server.getTickCount();
                    FieldReply reply = FieldRequests.handle(owner, FieldRequest.on(FASTER, 2));
                    helper.assertValueEqual(reply.reason(), RejectionReason.NONE, "reason");
                    helper.assertTrue(reply.active(), "still active");
                    helper.assertValueEqual(reply.rateQuarters(), FASTER, "applied rate");
                    helper.assertValueEqual(reply.effectiveTick(), now + 1L, "effective tick");
                    helper.assertValueEqual(fx.manager.activeField(owner.getUUID()).rateQuarters(), FASTER,
                            "registry rate");
                    helper.assertValueEqual(fx.governing(owner).rateQuarters(), FAST,
                            "this tick's index keeps the old rate");
                    helper.assertValueEqual(fx.changes, List.of(fx.dimension(), fx.dimension()),
                            "activation and rate change notified");
                    FieldReply same = FieldRequests.handle(owner, FieldRequest.on(FASTER, 3));
                    helper.assertValueEqual(same.reason(), RejectionReason.NONE, "same rate again");
                    helper.assertValueEqual(fx.changes.size(), 2, "an unchanged request notifies nothing");
                    effective[0] = reply.effectiveTick();
                }));
        fx.expectFirstTickWith(sequence, owner, FASTER, effective);
    }

    @GameTest(template = "empty", batch = "localtime_sync_notify")
    public static void changeNotificationsAndTheSentStateFollowEveryChange(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        ResourceKey<Level> dim = fx.dimension();
        fx.step(() -> {
            helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, 1)).reason(),
                    RejectionReason.NONE, "activation");
            helper.assertValueEqual(fx.changes, List.of(dim), "activation notifies");
            helper.assertTrue(FieldSync.isPending(dim), "the dimension awaits a field-state message");
            FieldStates state = FieldSync.stateOf(helper.getLevel());
            helper.assertValueEqual(state.dimension(), dim.location().toString(), "state dimension");
            FieldStates.Entry entry = state.fieldOf(owner.getUUID());
            helper.assertTrue(entry != null, "state lists the new field");
            helper.assertValueEqual(entry.entityId(), owner.getId(), "owner entity id");
            helper.assertValueEqual(entry.rateQuarters(), FAST, "rate");
            helper.assertValueEqual(entry.radius(), ServerConfig.radius(), "radius");
        }).run();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertFalse(FieldSync.isPending(dim), "waiting for the flush"))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(fx.governing(owner) != null, "flushed only after the snapshot includes it");
                    FieldRequests.handle(owner, FieldRequest.on(FASTER, 2));
                    helper.assertValueEqual(fx.changes, List.of(dim, dim), "rate change notifies");
                    helper.assertValueEqual(FieldSync.stateOf(helper.getLevel()).fieldOf(owner.getUUID()).rateQuarters(),
                            FASTER, "state shows the new rate");
                    FieldRequests.handle(owner, FieldRequest.off(3));
                    helper.assertValueEqual(fx.changes, List.of(dim, dim, dim), "deactivation notifies");
                    helper.assertValueEqual(FieldSync.stateOf(helper.getLevel()).fields(), List.of(),
                            "state is empty after deactivation");
                    helper.assertValueEqual(FieldRequests.handle(owner, FieldRequest.on(FAST, 4)).reason(),
                            RejectionReason.NONE, "re-activation");
                    helper.assertValueEqual(fx.changes.size(), 4, "re-activation notifies");
                    fx.server.getPlayerList().deop(owner.getGameProfile()); // dropped by the next snapshot
                    helper.assertValueEqual(fx.changes.size(), 4, "de-op itself changes nothing yet");
                }))
                .thenWaitUntil(() -> helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null,
                        "waiting for the snapshot-time drop"))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(fx.changes, List.of(dim, dim, dim, dim, dim),
                            "the snapshot-time drop (authority revoked) notifies");
                    helper.assertFalse(FieldSync.isPending(dim),
                            "a drop made by the snapshot is flushed in the same tick, after the snapshot");
                    helper.assertValueEqual(FieldSync.stateOf(helper.getLevel()).fields(), List.of(), "state empty");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_death")
    public static void deathNotifiesAndEmptiesTheState(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer bystander = fx.player(true);
        ResourceKey<Level> dim = fx.dimension();
        fx.step(() -> {
            FieldRequests.handle(owner, FieldRequest.on(FAST, 1));
            FieldRequests.handle(bystander, FieldRequest.on(FASTER, 1));
            helper.assertValueEqual(FieldSync.stateOf(helper.getLevel()).fields().size(), 2, "two fields");
            owner.kill();
            helper.assertFalse(owner.isAlive(), "owner should be dead");
            helper.assertValueEqual(fx.changes, List.of(dim, dim, dim), "two activations and the death notify");
            FieldStates state = FieldSync.stateOf(helper.getLevel());
            helper.assertTrue(state.fieldOf(owner.getUUID()) == null, "the dead owner's field is gone");
            helper.assertTrue(state.fieldOf(bystander.getUUID()) != null, "the other field remains");
            helper.assertTrue(FieldSync.isPending(dim), "the change awaits sending");
        }).run();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertFalse(FieldSync.isPending(dim), "waiting for the flush"))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_sync_codecs")
    public static void payloadsRoundTripThroughFriendlyByteBuf(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer mock = fx.player(false);
        fx.step(() -> {
            roundTrip(helper, Payloads.Request.CODEC, new Payloads.Request(FieldRequest.on(FAST, Integer.MIN_VALUE)));
            roundTrip(helper, Payloads.Request.CODEC, new Payloads.Request(FieldRequest.off(7)));
            roundTrip(helper, Payloads.Reply.CODEC, new Payloads.Reply(
                    new FieldReply(-9, true, 2048, EffectiveTick.MAX, RejectionReason.STALE)));
            roundTrip(helper, Payloads.Reply.CODEC, new Payloads.Reply(
                    new FieldReply(2, false, 0, 0, RejectionReason.NOT_ALIVE)));
            roundTrip(helper, Payloads.Reply.CODEC, new Payloads.Reply(
                    new FieldReply(1, false, 0, 0, RejectionReason.DIMENSION_FULL)));
            roundTrip(helper, Payloads.Fields.CODEC, new Payloads.Fields(new FieldStates("minecraft:overworld",
                    List.of(new FieldStates.Entry(UUID.randomUUID(), 42, FAST, 8),
                            new FieldStates.Entry(UUID.randomUUID(), -1, 1, 32)))));
            roundTrip(helper, Payloads.Fields.CODEC, new Payloads.Fields(new FieldStates("minecraft:the_end", List.of())));
            roundTrip(helper, Payloads.Settings.CODEC, new Payloads.Settings(new ServerSettings(8, List.of(1, 2, 8, 16, 32))));
            roundTrip(helper, Payloads.Settings.CODEC, new Payloads.Settings(new ServerSettings(1, List.of())));
            roundTrip(helper, Payloads.Settings.CODEC, new Payloads.Settings(FieldSync.settings()));

            // Malformed input is refused with a DecoderException, which closes the sender's connection.
            FriendlyByteBuf bad = new FriendlyByteBuf(Unpooled.buffer());
            bad.writeByte(2).writeVarInt(FAST).writeInt(1);
            expectDecoderException(helper, () -> Payloads.Request.CODEC.decode(bad), "boolean byte 2");
            FriendlyByteBuf offWithRate = new FriendlyByteBuf(Unpooled.buffer());
            offWithRate.writeByte(0).writeVarInt(FAST).writeInt(1);
            expectDecoderException(helper, () -> Payloads.Request.CODEC.decode(offWithRate), "off with a rate");
            FriendlyByteBuf hugeCount = new FriendlyByteBuf(Unpooled.buffer());
            hugeCount.writeUtf("minecraft:overworld").writeVarInt(Integer.MAX_VALUE);
            expectDecoderException(helper, () -> Payloads.Fields.CODEC.decode(hugeCount), "forged count");

            // A mock player's connection has negotiated no channel: sending is skipped, not attempted.
            helper.assertFalse(mock.connection.hasChannel(Payloads.Settings.TYPE), "mock connection has no channel");
            helper.assertFalse(FieldSync.send(mock, new Payloads.Settings(FieldSync.settings())), "send skipped");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    private static <T> void roundTrip(GameTestHelper helper, StreamCodec<FriendlyByteBuf, T> codec, T value) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        codec.encode(buf, value);
        T read = codec.decode(buf);
        helper.assertValueEqual(read, value, "round trip");
        helper.assertValueEqual(buf.readableBytes(), 0, "every byte consumed for " + value);
    }

    private static void expectDecoderException(GameTestHelper helper, Runnable decode, String what) {
        try {
            decode.run();
        } catch (DecoderException expected) {
            return;
        }
        helper.fail("expected a DecoderException: " + what);
    }

    /** Creates mock players and guarantees cleanup on pass, failure and timeout. */
    private static final class Fixture {
        final GameTestHelper helper;
        final MinecraftServer server;
        final FieldManager manager;
        /** Dimensions reported by the manager's change notification during this test. */
        final List<ResourceKey<Level>> changes = new ArrayList<>();
        private final FieldManager.ChangeListener recorder = changes::add;
        private final List<ServerPlayer> players = new ArrayList<>();
        private int sequence;

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.manager = FieldManager.get(server);
            if (manager == null) {
                helper.fail("no FieldManager for the running server");
            }
            // Registered before any player exists, so a failed or timed-out test cannot leave a mock player opped.
            helper.testInfo.addListener(new GameTestListener() {
                @Override
                public void testStructureLoaded(GameTestInfo testInfo) {
                }

                @Override
                public void testPassed(GameTestInfo test, GameTestRunner runner) {
                    cleanup();
                }

                @Override
                public void testFailed(GameTestInfo test, GameTestRunner runner) {
                    cleanup();
                }

                @Override
                public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {
                }
            });
            manager.addChangeListener(recorder);
        }

        @SuppressWarnings("removal") // the only mock ServerPlayer factory in 1.21.1's GameTestHelper
        ServerPlayer player(boolean operator) {
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            players.add(player);
            if (operator) {
                server.getPlayerList().op(player.getGameProfile());
            }
            return player;
        }

        /**
         * A new session for {@code profile}'s UUID: a new player object placed in the player list exactly as
         * {@code GameTestHelper.makeMockServerPlayerInLevel} does, but with the given profile.
         */
        ServerPlayer reconnect(GameProfile profile, boolean operator) {
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
            ServerPlayer player = new ServerPlayer(server, helper.getLevel(), profile, cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            players.add(player);
            if (operator) {
                server.getPlayerList().op(profile);
            }
            return player;
        }

        int nextSequence() {
            return ++sequence;
        }

        ResourceKey<Level> dimension() {
            return helper.getLevel().dimension();
        }

        /** The field that governs {@code player}'s feet in this tick's index, or null. */
        Field governing(ServerPlayer player) {
            FieldIndex index = FieldManager.indexFor(helper.getLevel());
            Vec3 p = player.getRootVehicle().position();
            return index.resolve(p.x, p.y, p.z);
        }

        /**
         * Waits for the first tick whose index has {@code owner}'s field at {@code rate}, and checks that this tick is
         * exactly {@code effective[0]}. The wait condition runs every tick after the levels have ticked, so the first
         * tick it passes is the first tick whose snapshot includes the change.
         */
        void expectFirstTickWith(GameTestSequence sequence, ServerPlayer owner, int rate, long[] effective) {
            long[] seenAt = {-1};
            sequence
                    .thenWaitUntil(() -> {
                        seenAt[0] = server.getTickCount();
                        Field f = governing(owner);
                        helper.assertTrue(f != null && f.owner().equals(owner.getUUID()) && f.rateQuarters() == rate,
                                "waiting for the index to show the change");
                    })
                    .thenExecute(step(() -> helper.assertValueEqual(seenAt[0], effective[0],
                            "first tick whose index includes the change")))
                    .thenExecute(this::cleanup)
                    .thenSucceed();
        }

        Runnable step(Runnable body) {
            return () -> {
                try {
                    body.run();
                } catch (RuntimeException | Error e) {
                    cleanup();
                    throw e;
                }
            };
        }

        /** Idempotent. Removes the listener first so that cleanup's own deactivations are not recorded. */
        void cleanup() {
            manager.removeChangeListener(recorder);
            PlayerList list = server.getPlayerList();
            for (ServerPlayer p : players) {
                manager.deactivate(p);
                list.deop(p.getGameProfile());
                if (list.getPlayer(p.getUUID()) == p) {
                    list.remove(p);
                }
            }
            players.clear();
        }
    }
}
