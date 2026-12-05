package com.yubi.bond.elasticity;

/**
 * One price/quantity observation (e.g. a bond's traded clean price and the quantity demanded).
 *
 * @param price    positive, finite
 * @param quantity positive, finite (log-log needs strictly positive values)
 */
public record DemandObservation(double price, double quantity) {

    public DemandObservation {
        if (!Double.isFinite(price) || price <= 0.0) {
            throw new IllegalArgumentException("price must be finite and positive; got " + price);
        }
        if (!Double.isFinite(quantity) || quantity <= 0.0) {
            throw new IllegalArgumentException("quantity must be finite and positive; got " + quantity);
        }
    }
}
