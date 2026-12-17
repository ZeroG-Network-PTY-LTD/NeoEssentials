/**
 * The auction house: players list the stack in their hand for a price, others buy it from a chest
 * menu, and what isn't sold comes back.
 *
 * <h2>Lots</h2>
 * Every item the auction house holds is a {@link com.zerog.neoessentials.auctionhouse.Lot}, from
 * listing until someone takes it out: {@code ACTIVE} (for sale), {@code BUYING} (a buyer is
 * paying), {@code WAITING} (in a player's collection box, {@code /ah expired}: expired, cancelled
 * with a full inventory, or bought with a full inventory) and {@code DONE} (handed out). Items are
 * never dropped on the ground: what doesn't fit waits in the box.
 *
 * <h2>Where they are kept</h2>
 * {@link com.zerog.neoessentials.auctionhouse.LotStore}: with {@code storage.type} {@code mysql},
 * {@link com.zerog.neoessentials.auctionhouse.MySqlLotStore} (table {@code ne_auction_lots}, shared
 * by every server on the database, read again every 3 seconds); otherwise
 * {@link com.zerog.neoessentials.auctionhouse.FileLotStore} ({@code neoessentials/auction/lots/journal.jsonl}).
 * Every change is a compare-and-set on the lot's version, so two buyers, on one server or on two,
 * can't both get a lot. Readable records of every listing, sale, cancellation, expiry and
 * collection are in {@code neoessentials/auction/records/} ({@link com.zerog.neoessentials.auctionhouse.AuctionLog}).
 *
 * <h2>Order of a hand-over</h2>
 * All on the server thread, in one go: check, save the change of the lot, then move the item and
 * save the player's file right away ({@code util.SaveNow}), so a crash can't roll the
 * inventory back behind the lot records. Listing: save the lot, then take the item. Handing out:
 * save the lot, then give the item.
 *
 * <h2>Buying</h2>
 * {@link com.zerog.neoessentials.auctionhouse.Trades#buy}: reserve the lot (a claim with a random
 * token and the bank's newest transaction number), one bank payment with every move (price less
 * tax to the seller, tax to the tax account, reason {@code auction.buy}, the token at the start of
 * the note), then record the sale into the buyer's box, and take it out of the box for the buyer
 * if it fits. If the server stops in between or the bank can't confirm the payment, the lot stays
 * reserved; once a server has seen the claim for ten minutes, it reads the bank's ledger after
 * that transaction number for the token and either gives the lot to the buyer's box or puts it
 * back on sale.
 *
 * <h2>Old data</h2>
 * At the first start with the economy on, the old {@code auction_listings} and
 * {@code auction_expired} records are read through the storage the server uses
 * ({@link com.zerog.neoessentials.auctionhouse.OldListings}) and brought over once, with their ids,
 * items, sellers, prices and the time they had left. Unreadable records are listed in
 * {@code records/imports/}. The old records stay as they were, as the backup.
 *
 * <h2>auction.json</h2>
 * {@code config/neoessentials/auction.json}, made once from the old {@code config/auctionhouse.json}
 * and read again by {@code /ah reload}; see {@link com.zerog.neoessentials.auctionhouse.AuctionSettings}.
 *
 * <p>Not API: other mods listen to {@code com.zerog.neoessentials.api.economy.auction.AuctionEvent}.
 */
package com.zerog.neoessentials.auctionhouse;
