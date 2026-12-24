package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.money.api.AfterEvents;
import com.zerog.neoessentials.money.api.Convert;
import com.zerog.neoessentials.money.api.PaymentGate;
import com.zerog.neoessentials.money.command.EcoCommand.Action;
import com.zerog.neoessentials.money.command.EcoCommand.Tally;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.IEventBus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /eco} apart from the game: one payment per player, nothing opened by a refusal, and reading the player argument. */
class EcoCommandTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);
    /** Has no account. */
    static final UUID CAROL = new UUID(0, 3);
    /** The maximum balance is $10,000.00; new accounts start with $1.00. */
    static final long MAX = 1_000_000, STARTING = 100;

    @TempDir Path dir;
    IEventBus bus;
    Bank bank;
    PaymentGate gate;
    EcoCommand.Money money;

    @BeforeEach void bank() throws Exception {
        bus = BusBuilder.builder().build();
        bank = new Bank(new FileLedger(dir), AccountRules.between(0, MAX), List.of(COINS), Clock.systemUTC());
        AfterEvents after = new AfterEvents(bus, tx -> Convert.transaction(tx, Map.of("coins", COINS)), () -> {});
        bank.addListener(after);
        gate = new PaymentGate(bank, bus, Runnable::run, () -> true, Duration.ofSeconds(5), COINS, c -> STARTING, r -> {}, after, Clock.systemUTC());
        bank.openAccount(AccountId.player(ALICE), COINS, 10_000, "test");
        bank.openAccount(AccountId.player(BOB), COINS, 0, "test");
        money = new EcoCommand.Money() {
            @Override public Currency currency() { return COINS; }
            @Override public PaymentResult pay(Payment payment, boolean openMissing) { return gate.pay(payment, openMissing).result(); }
            // As Economy.setBalance does it, on the "server thread" this test runs on.
            @Override public Optional<PaymentResult> setBalance(UUID player, long target, String reason, String by, String note, boolean openMissing) {
                OptionalLong current = bank.balance(AccountId.player(player), COINS);
                if (current.isEmpty() && !openMissing) return Optional.of(new Rejected(Reason.NO_ACCOUNT, AccountId.player(player)));
                long difference = target - current.orElse(STARTING);
                if (difference == 0) return current.isPresent() ? Optional.empty() : Optional.of(gate.open(player, by).result());
                AccountId account = AccountId.player(player);
                Payment p = difference > 0 ? Payment.of(reason, by).move(AccountId.SERVER, account, COINS, difference)
                    : Payment.of(reason, by).move(account, AccountId.SERVER, COINS, -difference);
                return Optional.of(gate.pay(p.note(note), openMissing).result());
            }
        };
    }

    @AfterEach void close() throws Exception {
        bank.close();
    }

    boolean hasAccount(UUID player) { return bank.balance(AccountId.player(player), COINS).isPresent(); }
    long balance(UUID player) { return bank.balance(AccountId.player(player), COINS).orElse(-1); }

    // #139: a refused change opens no account

    @Test void aRefusedGiveLeavesNoNewAccount() {
        long seq = bank.lastSeq();
        Optional<PaymentResult> tooMuch = EcoCommand.apply(money, Action.GIVE, CAROL, MAX, "console");
        assertEquals(new Rejected(Reason.ABOVE_MAXIMUM, AccountId.player(CAROL)), tooMuch.orElseThrow());
        assertFalse(hasAccount(CAROL), "the refused give opened no account");
        assertEquals(seq, bank.lastSeq(), "nothing was written");

        Optional<PaymentResult> fine = EcoCommand.apply(money, Action.GIVE, CAROL, 500, "console");
        assertTrue(fine.orElseThrow().ok(), fine.toString());
        assertEquals(STARTING + 500, balance(CAROL), "the starting balance, then the gift");
    }

    @Test void aGiveCancelledByAModLeavesNoNewAccount() {
        bus.addListener(PaymentAttemptEvent.class, event -> event.cancel("no gifts today"));
        assertEquals(Reason.CANCELLED, ((Rejected) EcoCommand.apply(money, Action.GIVE, CAROL, 500, "console").orElseThrow()).why());
        assertFalse(hasAccount(CAROL));
    }

    @Test void aRefusedTakeOrSetLeavesNoNewAccount() {
        // Carol would start with $1.00, so $5.00 can't be taken.
        assertEquals(Reason.INSUFFICIENT_FUNDS, ((Rejected) EcoCommand.apply(money, Action.TAKE, CAROL, 500, "console").orElseThrow()).why());
        assertEquals(Reason.ABOVE_MAXIMUM, ((Rejected) EcoCommand.apply(money, Action.SET, CAROL, MAX + 1, "console").orElseThrow()).why());
        assertFalse(hasAccount(CAROL));

        assertTrue(EcoCommand.apply(money, Action.SET, CAROL, 2_500, "console").orElseThrow().ok());
        assertEquals(2_500, balance(CAROL));
    }

    // Several players at once (a selector)

    @Test void aSelectorPaysEveryPlayerOnceAndSumsUp() {
        List<UUID> told = new ArrayList<>();
        long seq = bank.lastSeq();
        Tally tally = EcoCommand.changeAll(money, Action.GIVE, List.of(ALICE, BOB, CAROL), 500, "@", (p, r) -> fail("refused " + p), told::add);
        assertEquals(new Tally(3, 3, 0, 1_500), tally);
        assertEquals(List.of(ALICE, BOB, CAROL), told);
        assertEquals(10_500, balance(ALICE));
        assertEquals(500, balance(BOB));
        assertEquals(STARTING + 500, balance(CAROL));
        assertEquals(seq + 4, bank.lastSeq(), "one payment each, and Carol's opening");
        assertEquals("commands.neoessentials.eco.give_many", tally.replyKey(Action.GIVE));
    }

    @Test void oneRefusalDoesNotStopTheOthers() {
        bank.openAccount(AccountId.player(CAROL), COINS, MAX - 100, "test");
        List<UUID> refused = new ArrayList<>(), told = new ArrayList<>();
        Tally tally = EcoCommand.changeAll(money, Action.GIVE, List.of(ALICE, CAROL, BOB), 500, "@",
            (p, r) -> refused.add(p), told::add);
        assertEquals(new Tally(3, 2, 1, 1_000), tally);
        assertEquals(List.of(CAROL), refused);
        assertEquals(List.of(ALICE, BOB), told);
        assertEquals(MAX - 100, balance(CAROL));
    }

    @Test void takingFromSeveralCountsOnlyWhatWasTaken() {
        Tally tally = EcoCommand.changeAll(money, Action.TAKE, List.of(ALICE, BOB), 2_000, "@", (p, r) -> {}, p -> {});
        assertEquals(new Tally(2, 1, 1, 2_000), tally, "Bob has nothing to take");
        assertEquals(8_000, balance(ALICE));
        assertEquals("commands.neoessentials.eco.take_many", tally.replyKey(Action.TAKE));
    }

    @Test void aSelectorThatMatchesNobodyChangesNothing() {
        long seq = bank.lastSeq();
        Tally tally = EcoCommand.changeAll(money, Action.GIVE, List.of(), 500, "@", (p, r) -> fail(), p -> fail());
        assertEquals(new Tally(0, 0, 0, 0), tally);
        assertEquals(seq, bank.lastSeq());
        assertEquals("commands.neoessentials.eco.no_match", tally.replyKey(Action.GIVE));
    }

    @Test void settingSeveralToTheirBalanceAlreadyCountsAsDone() {
        Tally tally = EcoCommand.changeAll(money, Action.SET, List.of(ALICE, BOB), 10_000, "@", (p, r) -> fail(), p -> {});
        assertEquals(new Tally(2, 2, 0, 0), tally);
        assertEquals(10_000, balance(BOB));
    }

    // Reading the player argument

    static final class Source {}

    CommandDispatcher<Source> eco() {
        CommandDispatcher<Source> d = new CommandDispatcher<>();
        d.register(LiteralArgumentBuilder.<Source>literal("eco").then(LiteralArgumentBuilder.<Source>literal("give")
            .then(RequiredArgumentBuilder.<Source, EntitySelector>argument(EcoCommand.PLAYER, EntityArgument.players())
                .then(RequiredArgumentBuilder.<Source, Integer>argument("amount", IntegerArgumentType.integer(1)).executes(c -> 1)))));
        return d;
    }

    @Test void aPlainNameIsReadAsTypedAndIsNoSelector() {
        String input = "eco give Steve_2 5";
        ParseResults<Source> parsed = eco().parse(input, new Source());
        assertTrue(parsed.getExceptions().isEmpty(), parsed.getExceptions().toString());
        CommandContext<Source> ctx = parsed.getContext().build(input);
        assertFalse(ctx.getArgument(EcoCommand.PLAYER, EntitySelector.class).usesSelector());
        assertEquals("Steve_2", EcoCommand.typed(ctx, EcoCommand.PLAYER));
        assertEquals("", EcoCommand.typed(ctx, "nothing"));
    }

    /** The game's own rule: a source without OP level 2 (here, one that has no level at all) can't use a selector. */
    @Test void aSourceWithoutOpCannotUseASelector() {
        ParseResults<Source> parsed = eco().parse("eco give @a 5", new Source());
        assertTrue(parsed.getReader().canRead() || !parsed.getExceptions().isEmpty(), "@a does not parse for this source");
    }

    /** A source like the console or a command block, as the selector parser sees it: only its permission level counts. */
    static SharedSuggestionProvider withLevel(int level) {
        return (SharedSuggestionProvider) Proxy.newProxyInstance(EcoCommandTest.class.getClassLoader(),
            new Class<?>[]{SharedSuggestionProvider.class}, (proxy, method, args) -> {
                // 26.1: the parser asks permissions() for COMMANDS_ENTITY_SELECTORS, which a level set grants from level 2.
                if (method.getName().equals("permissions")) return LevelBasedPermissionSet.forLevel(PermissionLevel.byId(level));
                if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                throw new UnsupportedOperationException(method.getName());
            });
    }

    static <S> CommandDispatcher<S> ecoFor() {
        CommandDispatcher<S> d = new CommandDispatcher<>();
        d.register(LiteralArgumentBuilder.<S>literal("eco").then(LiteralArgumentBuilder.<S>literal("give")
            .then(RequiredArgumentBuilder.<S, EntitySelector>argument(EcoCommand.PLAYER, EntityArgument.players())
                .then(RequiredArgumentBuilder.<S, Integer>argument("amount", IntegerArgumentType.integer(1)).executes(c -> 1)))));
        return d;
    }

    /**
     * The other side of the game's rule: OP level 2 (command blocks, the console, RCON, operators) may
     * use a selector, level 0 may not. {@code @s} stands in for the others, which need the game's entity
     * types to parse and so can't be read without the game.
     */
    @Test void aSourceWithOpLevelTwoCanUseASelector() {
        String input = "eco give @s 5";
        ParseResults<SharedSuggestionProvider> op = EcoCommandTest.<SharedSuggestionProvider>ecoFor().parse(input, withLevel(2));
        assertTrue(op.getExceptions().isEmpty(), op.getExceptions().toString());
        assertFalse(op.getReader().canRead(), "the whole command parsed");
        CommandContext<SharedSuggestionProvider> ctx = op.getContext().build(input);
        assertTrue(ctx.getArgument(EcoCommand.PLAYER, EntitySelector.class).usesSelector());
        assertEquals("@s", EcoCommand.typed(ctx, EcoCommand.PLAYER));

        ParseResults<SharedSuggestionProvider> player = EcoCommandTest.<SharedSuggestionProvider>ecoFor().parse(input, withLevel(0));
        assertTrue(player.getReader().canRead() || !player.getExceptions().isEmpty(), "level 0 can't use @s");
    }

    @Test void aNameTooLongForMinecraftIsRefusedByTheParser() {
        ParseResults<Source> parsed = eco().parse("eco give ThisNameIsFarTooLong 5", new Source());
        assertTrue(parsed.getReader().canRead() || !parsed.getExceptions().isEmpty());
    }
}
