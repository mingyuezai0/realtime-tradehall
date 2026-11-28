package com.realtime.tradehall.client;

import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.Listing;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side mirror of the market. The server owns the truth; this is just the
 * last snapshot we received, kept outside the screens so it survives closing and
 * reopening the trade hall.
 */
public final class ClientMarket {

    private static final List<Listing> LISTINGS = new ArrayList<>();
    private static final long[] BALANCES = new long[Currency.ALL.size()];
    private static int ownListingCount = 0;
    private static int maxListings = 20;
    private static long lastUpdateMillis = 0L;

    private ClientMarket() {
    }

    public static void update(List<Listing> snapshot, long[] balances,
                              int ownCount, int maxCount) {
        LISTINGS.clear();
        LISTINGS.addAll(snapshot);
        for (int i = 0; i < BALANCES.length && i < balances.length; i++) {
            BALANCES[i] = balances[i];
        }
        ownListingCount = ownCount;
        maxListings = maxCount;
        lastUpdateMillis = System.currentTimeMillis();
    }

    public static void clear() {
        LISTINGS.clear();
        for (int i = 0; i < BALANCES.length; i++) {
            BALANCES[i] = 0;
        }
        ownListingCount = 0;
        lastUpdateMillis = 0L;
    }

    public static List<Listing> listings() {
        return new ArrayList<>(LISTINGS);
    }

    /** Listings visible under a currency filter (null = all five). */
    public static List<Listing> listingsIn(Currency filter) {
        if (filter == null) {
            return listings();
        }
        List<Listing> out = new ArrayList<>();
        for (Listing l : LISTINGS) {
            if (l.getCurrency() == filter) {
                out.add(l);
            }
        }
        return out;
    }

    public static long balance(Currency currency) {
        return BALANCES[currency.ordinal()];
    }

    public static int ownListingCount() {
        return ownListingCount;
    }

    public static int maxListings() {
        return maxListings;
    }

    public static long lastUpdateMillis() {
        return lastUpdateMillis;
    }
}