package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * The elements by which the watch of {@link FixtureSources#watchOwner} says how the owner of an item is found, right
 * ones and wrong ones: the fixture has the first.
 */
@RequiredArgsConstructor
enum OwnerElements {

    ORDER_OF(FixtureSources.OWNER_LOOKUP),
    HELD_ORDER_OF("ownerLookup = OrderLookupsRefs.HeldOrderOf.class,"),
    NO_ORDER("ownerLookup = OrderLookupsRefs.NoOrder.class,"),
    NULL_ORDER("ownerLookup = OrderLookupsRefs.NullOrder.class,"),
    STORED_ORDER_OF("ownerLookup = OrderLookupsRefs.StoredOrderOf.class,"),
    ORDER("owner = ItemRefs.Order.class,"),
    PLACED_IN("owner = ItemRefs.PlacedIn.class,"),

    NEITHER(""),
    EMPTY_OWNER("owner = {},"),
    ORDER_AND_ORDER_OF(ORDER.text + " " + ORDER_OF.text),

    /** An {@code owner} that is a property of the order, not of the item, beside a lookup that fits. */
    WRONG_OWNER_AND_ORDER_OF("owner = OrderRefs.Id.class, " + ORDER_OF.text),
    TWO_OWNERS("owner = {ItemRefs.Order.class, ItemRefs.PlacedIn.class},"),
    TWO_LOOKUPS("ownerLookup = {OrderLookupsRefs.OrderOf.class, OrderLookupsRefs.NoOrder.class},"),

    /** A lookup that takes the order rather than the item. */
    UNRELATED("ownerLookup = OrderLookupsRefs.Unrelated.class,");

    private final String text;

    /** The fixture, whose watch declares these elements in place of its own. */
    Map<TypeName, String> sources() {
        Map<TypeName, String> sources = FixtureSources.watchOwner();
        sources.put(ShopTypes.ORDERS,
                FixtureSources.replaced(sources.get(ShopTypes.ORDERS), FixtureSources.OWNER_LOOKUP, text));
        return sources;
    }
}
