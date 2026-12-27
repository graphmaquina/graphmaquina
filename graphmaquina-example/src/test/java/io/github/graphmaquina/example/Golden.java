package io.github.graphmaquina.example;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The checked-in diagrams of the example's machines, each with the name its resource has. */
@Getter
@RequiredArgsConstructor
enum Golden {

    ORDER("golden/order.dot"),
    ITEM("golden/item.dot"),
    ACCOUNT("golden/account.dot");

    private final String resource;
}
