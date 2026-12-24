package deus.brainless.fsm;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class FSMTest {

    private static class TestState implements FSMState {
        private final String name;

        TestState(String name) { this.name = name; }

        @Override public String name() { return name; }

        @Override public boolean equals(Object o) {
            if (o instanceof TestState) return ((TestState) o).name.equals(name);
            return false;
        }
        @Override public int hashCode() { return name.hashCode(); }
    }

    private static final TestState IDLE = new TestState("idle");
    private static final TestState WALKING = new TestState("walking");
    private static final TestState RUN = new TestState("run");
    private static final TestState NONEXISTENT = new TestState("nonexistent");

    private static class AlwaysTrueContext {
        boolean isCondition1() { return true; }
    }

    private FSM<AlwaysTrueContext> fsm;
    private AlwaysTrueContext context;

    @BeforeEach void setUp() {
        context = new AlwaysTrueContext();

        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .transition(IDLE, (ctx) -> WALKING)
            .transition(WALKING, (ctx) -> IDLE)
            .transition(RUN, (ctx) -> IDLE)
            .always(ctx -> true, RUN)
            .build();

        fsm = new FSM<>(def, IDLE);
    }

    @Test void testInitialState() {
        assertEquals("idle", fsm.current().name());
    }

    @Test void testDispatchFollowsTransitionFromCurrentState() {
        assertTrue(fsm.dispatch(context));
        assertEquals("walking", fsm.current().name());
    }

    @Test void testDispatchToWalkingThenIdle() {
        assertTrue(fsm.dispatch(context));
        assertEquals("walking", fsm.current().name());

        assertTrue(fsm.dispatch(context));
        assertEquals("idle", fsm.current().name());
    }

    @Test void testPreviousState() {
        fsm.dispatch(context);
        assertNotNull(fsm.previous());
        assertEquals("idle", fsm.previous().name());
    }

    @Test void testDispatchWithoutTransitionForCurrentStateReturnsFalse() {
        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .transition(IDLE, (ctx) -> WALKING)
            .build();

        FSM<AlwaysTrueContext> stuck = new FSM<>(def, RUN);
        assertFalse(stuck.dispatch(context));
        assertEquals("run", stuck.current().name());
    }

    @Test void testAlwaysRuleTargetIsTheDestinationState() {
        boolean result = fsm.update(context);
        assertTrue(result);
        assertEquals("run", fsm.current().name());
        assertEquals("idle", fsm.previous().name());
    }

    @Test void testRuleDoesNotNeedATransitionRegisteredForItsTarget() {
        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .always(ctx -> true, RUN)
            .build();
        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);

        assertTrue(machine.update(context));
        assertEquals("run", machine.current().name());
    }

    @Test void testTransitionsAreKeyedBySourceState() {
        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .transition(WALKING, (ctx) -> RUN)
            .build();

        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);
        assertFalse(machine.dispatch(context));
        assertEquals("idle", machine.current().name());

        machine.forceState(context, WALKING);
        assertTrue(machine.dispatch(context));
        assertEquals("run", machine.current().name());
    }

    @Test void testOnEnterAndOnExitOnDispatch() {
        List<String> log = new ArrayList<>();

        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .transition(IDLE, (ctx) -> WALKING)
            .onExit(IDLE, (ctx, to) -> log.add("exit:idle->" + to.name()))
            .onEnter(WALKING, (ctx, from) -> log.add("enter:walking<- " + from.name()))
            .build();

        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);
        boolean result = machine.dispatch(context);

        assertTrue(result);
        assertEquals("walking", machine.current().name());
        assertEquals("idle", machine.previous().name());
        assertEquals(List.of("exit:idle->walking", "enter:walking<- idle"), log);
    }

    @Test void testForceStateTransitionsWithoutTransitionTable() {
        List<String> log = new ArrayList<>();

        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .onExit(IDLE, (ctx, to) -> log.add("exit:idle->" + to.name()))
            .onEnter(WALKING, (ctx, from) -> log.add("enter:walking<- " + from.name()))
            .build();

        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);
        machine.forceState(context, WALKING);

        assertEquals("walking", machine.current().name());
        assertEquals("idle", machine.previous().name());
        assertEquals(List.of("exit:idle->walking", "enter:walking<- idle"), log);
    }

    @Test void testForceStateNoOpWhenSameState() {
        List<String> log = new ArrayList<>();

        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .onExit(IDLE, (ctx, to) -> log.add("exit"))
            .onEnter(IDLE, (ctx, from) -> log.add("enter"))
            .build();

        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);
        machine.forceState(context, IDLE);

        assertEquals("idle", machine.current().name());
        assertTrue(log.isEmpty());
    }

    @Test void testHooksNotTriggeredWhenStateDoesNotChange() {
        List<String> log = new ArrayList<>();

        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .transition(IDLE, (ctx) -> IDLE)
            .onExit(IDLE, (ctx, to) -> log.add("exit"))
            .onEnter(IDLE, (ctx, from) -> log.add("enter"))
            .build();

        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);
        assertFalse(machine.dispatch(context));
        assertEquals("idle", machine.current().name());
        assertTrue(log.isEmpty());
    }

    @Test void testUpdateReturnsFalseForSameDestination() {
        FSMDefinition<AlwaysTrueContext> def = FSMDefinition.<AlwaysTrueContext>builder()
            .always(ctx -> true, IDLE)
            .build();
        FSM<AlwaysTrueContext> machine = new FSM<>(def, IDLE);

        assertFalse(machine.update(context));
        assertNull(machine.previous());
    }
}
