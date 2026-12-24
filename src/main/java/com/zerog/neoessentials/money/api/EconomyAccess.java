package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.CurrencyInfo;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

/** What {@link ApiEconomy} needs from the running economy. A seam, so tests can run it on a bare bank. */
public interface EconomyAccess {
    Bank bank();

    PaymentGate gate();

    Currency mainCurrency();

    /** The main one first. */
    List<CurrencyInfo> currencyInfos();

    boolean acceptsPayments(UUID player);

    /** Runs tasks on the server thread; from the server thread itself it may run them at once. */
    Executor serverExecutor();

    boolean onServerThread();

    /** Where storage is read, never the server thread. */
    Executor reads();

    /** What {@code /sell} pays for the whole stack, in units of the main currency. Server thread. */
    Optional<Long> sellUnits(ItemStack stack, UUID seller);

    /** Units of the main currency as an amount. */
    default BigDecimal amount(long units) { return mainCurrency().toAmount(units); }
}
