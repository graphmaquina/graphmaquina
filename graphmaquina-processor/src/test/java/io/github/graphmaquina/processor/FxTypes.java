package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/**
 * The names of the types the fixtures of the package {@code fx} declare, or have generated, that several test files
 * use, and of the one type outside it that they take as an input. Each name is written out, a generated one too: the
 * tests pin what the generator and the processor call their types.
 */
final class FxTypes {

    static final TypeName DOC = new TypeName("fx.Doc");
    static final TypeName DOC_STATUS = new TypeName("fx.DocStatus");
    static final TypeName DOC_TRANSITION = new TypeName("fx.DocTransition");
    static final TypeName DOC_ACTIONS = new TypeName("fx.DocActions");
    static final TypeName DOCS = new TypeName("fx.Docs");
    static final TypeName DOCS_RUNTIME = new TypeName("fx.DocsRuntime");
    static final TypeName DOCS_TRANSITION_ANNOTATION = new TypeName("fx.DocsGraph.Transition");

    static final TypeName PAGE = new TypeName("fx.Page");
    static final TypeName PAGE_STATUS = new TypeName("fx.PageStatus");
    static final TypeName PAGE_TRANSITION = new TypeName("fx.PageTransition");
    static final TypeName PAGES = new TypeName("fx.Pages");
    static final TypeName PAGES_RUNTIME = new TypeName("fx.PagesRuntime");

    static final TypeName LIBRARY = new TypeName("fx.Library");
    static final TypeName LIBRARY_RUNTIME = new TypeName("fx.LibraryRuntime");
    static final TypeName UNDERSCORE_LIBRARY = new TypeName("fx._Library");
    static final TypeName SHELF = new TypeName("fx.Shelf");
    static final TypeName DESK = new TypeName("fx.Desk");
    static final TypeName BOTH = new TypeName("fx.Both");
    static final TypeName BOTH_RUNTIME = new TypeName("fx.BothRuntime");

    static final TypeName TICKETS = new TypeName("fx.Tickets");
    static final TypeName TICKETS_RUNTIME = new TypeName("fx.TicketsRuntime");
    static final TypeName REVIEWS = new TypeName("fx.Reviews");
    static final TypeName REVIEW_TRANSITION = new TypeName("fx.ReviewTransition");
    static final TypeName FLOW = new TypeName("fx.Flow");
    static final TypeName FLOWS = new TypeName("fx.Flows");
    static final TypeName ACTIONS = new TypeName("fx.Actions");

    static final TypeName PAYMENT = new TypeName("fx.Payment");
    static final TypeName BOOKINGS = new TypeName("fx.Bookings");
    static final TypeName BOOKINGS_RUNTIME = new TypeName("fx.BookingsRuntime");
    static final TypeName BOOKING_STATUS = new TypeName("fx.BookingStatus");
    static final TypeName BOOKING_TRANSITION = new TypeName("fx.BookingTransition");
    static final TypeName LEDGER = new TypeName("fx.Ledger");
    static final TypeName PAYMENTS = new TypeName("fx.Payments");
    static final TypeName PAYMENTS_RUNTIME = new TypeName("fx.PaymentsRuntime");
    static final TypeName ORDER = new TypeName("fx.Order");

    static final TypeName BASE = new TypeName("fx.Base");
    static final TypeName BASE_ACTIONS = new TypeName("fx.BaseActions");
    static final TypeName BASE_HOOKS = new TypeName("fx.BaseHooks");
    static final TypeName SUB_HOOKS = new TypeName("fx.SubHooks");
    static final TypeName NOTIFYING = new TypeName("fx.Notifying");
    static final TypeName LEFT = new TypeName("fx.Left");
    static final TypeName RIGHT = new TypeName("fx.Right");
    static final TypeName HOOKS = new TypeName("fx.Hooks");
    static final TypeName HOST = new TypeName("fx.Host");
    static final TypeName NAMED = new TypeName("fx.Named");
    static final TypeName RECORDER = new TypeName("fx.Recorder");
    static final TypeName NOTICE = new TypeName("fx.Notice");

    static final TypeName STORE = new TypeName("fx.Store");
    static final TypeName DOC_SERVICE = new TypeName("fx.DocService");
    static final TypeName MARK = new TypeName("fx.Mark");
    static final TypeName FAKE = new TypeName("fx.Fake");
    static final TypeName CONDITIONS = new TypeName("fx.Conditions");
    static final TypeName OTHER = new TypeName("fx.Other");
    static final TypeName STAGES = new TypeName("fx.Stages");
    static final TypeName TEXTS = new TypeName("fx.Texts");
    static final TypeName EXTERNAL = new TypeName("fx.external");
    static final TypeName OTHER_MARKER = new TypeName("fx.OtherMarker");
    static final TypeName BROKEN = new TypeName("fx.Broken");
    static final TypeName UNAVAILABLE = new TypeName("fx.Unavailable");
    static final TypeName CONSUMER = new TypeName("fx.Consumer");
    static final TypeName SCENARIO = new TypeName("fx.Scenario");

    static final TypeName VERDICT = new TypeName("external.Verdict");

    /** A written type that holds others. */
    static final TypeName HOLDER = new TypeName("fx.Holder");

    /** A written type with an annotation that is not of the library. */
    static final TypeName MARKED = new TypeName("fx.Marked");

    static final TypeName NOTICES = new TypeName("fx.Notices");

    /** The class that {@link Fixtures#OVERLOADS} declares. */
    static final TypeName OVERLOADS = new TypeName("fx.gen.Overloads");

    static final TypeName REVIEW_STATUS = new TypeName("fx.ReviewStatus");
    static final TypeName DRAFTS = new TypeName("fx.Drafts");
    static final TypeName SHELF_RUNTIME = new TypeName("fx.ShelfRuntime");
    static final TypeName NOTE = new TypeName("fx.Note");
    static final TypeName NOTE_STATUS = new TypeName("fx.NoteStatus");
    static final TypeName NOTE_TRANSITION = new TypeName("fx.NoteTransition");
    static final TypeName BUSY = new TypeName("fx.Busy");
    static final TypeName LIMITS = new TypeName("fx.Limits");

    static final TypeName TYPES = new TypeName("external.Types");

    private FxTypes() { }
}
