package io.github.graphmaquina.example;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The checked-in snapshots of the example's graphs, each with the name its resource has. */
@Getter
@RequiredArgsConstructor
public enum Contract {

    ORDER("contracts/order.graph"),
    ITEM("contracts/item.graph"),
    ACCOUNT("contracts/account.graph"),
    PROFILE("contracts/profile.graph");

    private final String resource;
}
