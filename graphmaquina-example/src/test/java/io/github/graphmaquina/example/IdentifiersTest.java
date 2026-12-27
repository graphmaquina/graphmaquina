package io.github.graphmaquina.example;

import static io.github.graphmaquina.example.ShopData.BATCH;
import static io.github.graphmaquina.example.ShopData.FIRST_ITEM;
import static io.github.graphmaquina.example.ShopData.ORDER_ID;
import static io.github.graphmaquina.test.TransitionFailureAssert.captureFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.example.billing.Booking;
import io.github.graphmaquina.example.billing.BookingId;
import io.github.graphmaquina.example.billing.Payment;
import io.github.graphmaquina.example.billing.PaymentId;
import io.github.graphmaquina.example.billing.Subscription;
import io.github.graphmaquina.example.billing.SubscriptionId;
import io.github.graphmaquina.example.item.Item;
import io.github.graphmaquina.example.item.ItemActions;
import io.github.graphmaquina.example.item.ItemId;
import io.github.graphmaquina.example.item.ItemStatus;
import io.github.graphmaquina.example.loan.Loan;
import io.github.graphmaquina.example.loan.LoanId;
import io.github.graphmaquina.example.onboarding.Account;
import io.github.graphmaquina.example.onboarding.AccountId;
import io.github.graphmaquina.example.order.Order;
import io.github.graphmaquina.example.order.OrderActions;
import io.github.graphmaquina.example.order.OrderId;
import io.github.graphmaquina.example.profile.Profile;
import io.github.graphmaquina.example.profile.ProfileId;
import io.github.graphmaquina.example.shipment.Shipment;
import io.github.graphmaquina.example.shipment.ShipmentId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** The identifier of each entity prints as the text it holds, so an entity and a machine print what a text would. */
class IdentifiersTest {

    private static final List<Function<String, Object>> IDENTIFIERS = List.of(OrderId::new, ItemId::new, LoanId::new,
            ProfileId::new, ShipmentId::new, BookingId::new, PaymentId::new, SubscriptionId::new, AccountId::new);

    @Test
    void anIdentifierPrintsItsTextAndEqualsAnotherOfTheSameText() {
        for (Function<String, Object> identifier : IDENTIFIERS) {
            assertEquals("x1", identifier.apply("x1").toString());
            assertEquals(identifier.apply("x1"), identifier.apply("x1"));
            assertNotEquals(identifier.apply("x1"), identifier.apply("x2"));
            assertThrows(NullPointerException.class, () -> identifier.apply(null));
        }
    }

    @Test
    void anEntityPrintsTheTextOfItsIdentifier() {
        Payment payment = new Payment(new PaymentId("p1"));
        assertEquals("Order#o1", new Order(ORDER_ID).toString());
        assertEquals("Item#i1", new Item(FIRST_ITEM, Optional.empty()).toString());
        assertEquals("Loan#l1", new Loan(new LoanId("l1"), Instant.EPOCH).toString());
        assertEquals("Profile#f1", new Profile(new ProfileId("f1")).toString());
        assertEquals("Shipment#s1", new Shipment(new ShipmentId("s1")).toString());
        assertEquals("Payment#p1", payment.toString());
        assertEquals("Booking#b1", new Booking(new BookingId("b1"), payment, payment).toString());
        assertEquals("Subscription#n1", new Subscription(new SubscriptionId("n1"), payment).toString());
        assertEquals("Account#a1", new Account(new AccountId("a1")).toString());
    }

    @Test
    void aMachinePrintsTheTextOfTheIdentifier() {
        Order order = new Order(ORDER_ID);
        new Item(FIRST_ITEM, Optional.of(order)).setStatus(ItemStatus.PACKED);
        try (ShopMachines shop = ShopMachinesRuntime.builder(Duration.ofSeconds(10),
                new OrderActions(new FakeGateway(), new FakeCarrier()), new ItemActions()).build()) {
            String message = captureFailure(() -> shop.orders().cancel(order, BATCH)).getMessage();
            assertTrue(message.contains("Order/OrderStatus#o1"), message);
        }
    }
}
