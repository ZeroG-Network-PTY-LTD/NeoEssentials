package com.zerog.neoessentials.shop.model;

/** The kind of a shop in {@link ShopData}. */
public enum ShopType {
    /** Admin sign shop: unlimited stock, trades with the server. */
    SIGN_ADMIN,
    /** Player sign shop: trades from the owner's chest with the owner. */
    SIGN_PLAYER,
    /** NPC shop. */
    NPC
}
