package com.furnistore.tenant.branch.domain;

/** Where stock sits inside a branch. IN_TRANSIT holds stock moving between branches. */
public enum LocationType {
    SHOWROOM, STOCKROOM, BIN, REPAIR, IN_TRANSIT
}
