/**
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.devives.commons.lifecycle;

import com.devives.commons.lang.ExceptionUtils;
import com.devives.commons.lang.ref.Ref;
import com.devives.commons.lang.call.Try;
import com.devives.commons.publisher.Publisher;
import com.devives.commons.state.InvalidStateException;
import com.devives.commons.state.State;
import com.devives.commons.state.StateHolder;
import com.devives.commons.state.Stateful;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Base implementation of {@link LifeCycle} that drives the state machine of {@link LifeCycleStates}
 * and notifies {@link LifeCycle.Listener}s about transitions.
 * <p>
 * Subclasses implement {@link #onStart()} and {@link #onStop()} and may override the
 * {@code onStarting}/{@code onStarted}/{@code onStopping}/{@code onStopped} hooks and
 * {@link #onFailure(Ref)}.
 *
 * <p><strong>State transitions.</strong></p>
 * <ul>
 *     <li>{@link #start()}: {@code STOPPED} (or {@code FAILED}, see {@link #isStartAfterFailAllowed()})
 *     &rarr; {@code STARTING} &rarr; {@code STARTED};
 *     <li>{@link #stop()}: {@code STARTED} &rarr; {@code STOPPING} &rarr; {@code STOPPED};
 *     <li>a hook failure during {@code start()} or {@code stop()} &rarr; {@code FAILED}; a failure of
 *     listener notification is routed by the {@link Publisher}'s error handler — the standard subclasses
 *     ({@link AbstractLifeCycle}, {@link AbstractSynchronizedLifeCycle}) wire it to their
 *     {@code handleListenerError}, which by default logs the error without failing the transition, while
 *     a handler that rethrows fails it. This class owns no publisher, so it notifies nobody.
 * </ul>
 * A call to {@code start()} or {@code stop()} made in any other state is rejected: unless a subclass
 * customizes the rejection by overriding {@link #onStartRejected(State, State[])} or
 * {@link #onStopRejected(State)}, it throws {@link InvalidStateException} and changes nothing &mdash;
 * neither operation is silently ignored by default. A rejection hook that returns normally makes the
 * rejected call return normally without performing the transition.
 *
 * <p><strong>Releasing resources.</strong></p>
 * This class does not track or release any resources: releasing them is the responsibility of subclasses.
 * <ul>
 *     <li>On a normal stop, resources acquired during start must be released in {@link #onStop()}
 *     (or {@link #onStopping()}/{@link #onStopped()}).
 *     <li>On a failure, {@code onStop()} is not called: {@code stop()} is not applicable in the
 *     {@link LifeCycleStates#FAILED} state and by default throws {@link InvalidStateException}; even a subclass
 *     suppressing the rejection via {@link #onStopRejected(State)} runs no stop hooks. Resources acquired before
 *     the failure must therefore be released
 *     in {@link #onFailure(Ref)}, which is called for failures of both {@code start()} and {@code stop()}.
 *     The stage at which the failure occurred, and hence which resources have already been acquired or released,
 *     can be determined from the current state (see {@link #onFailure(Ref)}).
 *     <li>If restart after a failure is allowed (see {@link #isStartAfterFailAllowed()}), {@code onStarting()}
 *     and {@code onStart()} may be called again on an object that failed earlier, so resources left over from
 *     the previous attempt must be released before that.
 * </ul>
 *
 * <p><strong>Thread safety.</strong></p>
 * This class is not thread-safe by itself: it does no synchronization and relies entirely on the
 * {@link StateHolder} passed to its constructor and the {@link Publisher} returned by
 * {@link #getPublisher()}.
 * <ul>
 *     <li>The transition into {@code STARTING}/{@code STOPPING} is a {@link StateHolder#trySet} call, which is
 *     atomic only if the holder makes it so. {@link com.devives.commons.state.StateHolderImpl} (used by
 *     {@link AbstractLifeCycle}) is a plain check-then-set over a non-volatile field, so concurrent calls of
 *     {@code start()}/{@code stop()} may run the operation more than once or interleave.
 *     <li>Hooks and listeners are called in the thread that called {@code start()}/{@code stop()};
 *     no lock is held while they run, unless a subclass takes one.
 *     <li>Thread safety of listener registration and notification is defined by the publisher
 *     returned by {@link #getPublisher()}.
 * </ul>
 * {@link AbstractSynchronizedLifeCycle} runs the whole of {@code start()}/{@code stop()}, including hooks and
 * listener notification, under the lock of its {@link com.devives.commons.state.SynchronizedStateHolder}:
 * concurrent callers are serialized and block until the running operation completes, after which they
 * see the new state and either perform their own transition or be rejected, as described above,
 * depending on that state.
 */
abstract class LifeCycleBase extends Stateful<State> implements LifeCycle {
    private static final long serialVersionUID = 1L;
    private volatile boolean startAfterFailAllowed_ = true;

    /**
     * The allowed initial states.
     */
    static final State[] ALLOWED_INITIAL_STATES = {
            LifeCycleStates.STARTED,
            LifeCycleStates.STOPPED, LifeCycleStates.FAILED
    };

    /**
     * Creates a life cycle object.
     *
     * @param stateHolder holder of the current state; its current value is used as the initial state.
     * @throws IllegalArgumentException the current value is not one of {@link #ALLOWED_INITIAL_STATES}.
     */
    protected LifeCycleBase(StateHolder<State> stateHolder) {
        super(validateInitialState(stateHolder));
    }

    /**
     * Returns whether {@link #start()} may be called again after a failure,
     * i.e. from the {@link LifeCycleStates#FAILED} state. Allowed by default.
     *
     * @return {@code true} if restart from {@code FAILED} is allowed.
     */
    protected boolean isStartAfterFailAllowed() {
        return startAfterFailAllowed_;
    }

    /**
     * Sets whether {@link #start()} may be called again after a failure.
     * If {@code false}, a call to {@code start()} in the {@link LifeCycleStates#FAILED} state is rejected
     * by {@link #onStartRejected(State, State[])}, which by default throws {@link InvalidStateException}.
     *
     * @param value {@code true} to allow restart from {@code FAILED}.
     */
    protected void setStartAfterFailAllowed(boolean value) {
        startAfterFailAllowed_ = value;
    }

    /**
     * Returns the publisher used to notify {@link LifeCycle.Listener}s.
     * <p>
     * This base class does not own a publisher: subclasses that support listeners declare one
     * and override this method.
     *
     * @return {@link Optional#empty()} by default: the object has no publisher, notifies nobody
     *         and cannot have listeners ({@link #addListener(Listener)} fails in that case).
     */
    protected Optional<Publisher<Listener>> getPublisher() {
        return Optional.empty();
    }

    /**
     * Registers a listener of life cycle events.
     *
     * @param listener the listener to register.
     * @throws NullPointerException  if {@code listener} is {@code null}.
     * @throws IllegalStateException if {@link #getPublisher()} is empty: the object has no publisher
     *                               and cannot have listeners.
     */
    protected void addListener(Listener listener) {
        Objects.requireNonNull(listener);
        getPublisher().orElseThrow(() -> new IllegalStateException("The publisher is not set: the object cannot have listeners."))
                .getListeners().add(listener);
    }

    /**
     * Unregisters a previously registered listener of life cycle events.
     *
     * @param listener the listener to unregister.
     * @throws NullPointerException  if {@code listener} is {@code null}.
     * @throws IllegalStateException if {@link #getPublisher()} is empty: the object has no publisher
     *                               and cannot have listeners.
     */
    protected void removeListener(Listener listener) {
        Objects.requireNonNull(listener);
        getPublisher().orElseThrow(() -> new IllegalStateException("The publisher is not set: the object cannot have listeners."))
                .getListeners().remove(listener);
    }

    /**
     * Returns whether the current state is {@link LifeCycleStates#STARTED}.
     *
     * @return {@code true} if the object is in the {@code STARTED} state.
     */
    protected boolean isStarted() {
        return getStateHolder().isExpected(LifeCycleStates.STARTED);
    }

    /**
     * Returns whether the current state is {@link LifeCycleStates#STARTING}.
     *
     * @return {@code true} if the object is in the {@code STARTING} state.
     */
    protected boolean isStarting() {
        return getStateHolder().isExpected(LifeCycleStates.STARTING);
    }

    /**
     * Returns whether the current state is {@link LifeCycleStates#STOPPING}.
     *
     * @return {@code true} if the object is in the {@code STOPPING} state.
     */
    protected boolean isStopping() {
        return getStateHolder().isExpected(LifeCycleStates.STOPPING);
    }

    /**
     * Returns whether the current state is {@link LifeCycleStates#STOPPED}.
     *
     * @return {@code true} if the object is in the {@code STOPPED} state.
     */
    protected boolean isStopped() {
        return getStateHolder().isExpected(LifeCycleStates.STOPPED);
    }

    /**
     * Returns whether the current state is {@link LifeCycleStates#FAILED}.
     *
     * @return {@code true} if the object is in the {@code FAILED} state.
     */
    protected boolean isFailed() {
        return getStateHolder().isExpected(LifeCycleStates.FAILED);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Applicable only in the {@link LifeCycleStates#STOPPED} state (or {@link LifeCycleStates#FAILED},
     * if {@link #isStartAfterFailAllowed()}); in any other state &mdash; including {@code STARTING} or
     * {@code STOPPING} of a transition already in progress &mdash; the call is rejected by
     * {@link #onStartRejected(State, State[])}, which by default throws
     * {@link InvalidStateException} and changes nothing.
     * In an applicable state switches to {@link LifeCycleStates#STARTING} and performs:
     * <ol>
     *     <li>{@link #onStarting()};
     *     <li>notification {@link LifeCycle.Listener#onStarting(LifeCycle)};
     *     <li>{@link #onStart()};
     *     <li>switch to {@link LifeCycleStates#STARTED};
     *     <li>{@link #onStarted()};
     *     <li>notification {@link LifeCycle.Listener#onStarted(LifeCycle)}.
     * </ol>
     * The {@link LifeCycleStates#STARTED} state is set before steps 5&ndash;6 run, so {@code stop()} invoked
     * from {@link #onStarted()} or {@link LifeCycle.Listener#onStarted(LifeCycle)} is an ordinary stop
     * transition in the {@code STARTED} state, not a reentrant call: the object legitimately ends stopped,
     * and this {@code start()} returns normally, having completed its own transition.
     * A failure in a hook step (1, 3, 5) calls {@link #onFailure(Ref)}, notifies listeners via
     * {@link LifeCycle.Listener#onFailure(LifeCycle, Throwable)} and sets the state to
     * {@link LifeCycleStates#FAILED}. A failure in a notification step (2, 6) is routed by the
     * {@link Publisher}'s error handler: in {@link AbstractLifeCycle} and {@link AbstractSynchronizedLifeCycle}
     * it goes to {@code handleListenerError}, which by default restores the interrupt flag and logs the
     * error, so the transition completes as {@code STARTED}; a handler that rethrows turns it into a
     * start failure. This class itself has no publisher, so notification steps cannot fail here.
     *
     * @throws Exception the start failure (possibly replaced by {@link #onFailure(Ref)}), if it returned
     *                   {@link FailureAction#RETHROW}, or an exception thrown during failure handling
     *                   (with the original failure added to it as suppressed).
     * @throws InvalidStateException the current state does not allow starting; thrown by the default
     *                               {@link #onStartRejected(State, State[])}, unless a subclass suppresses
     *                               the rejection (see above); unchecked.
     */
    @Override
    public void start() throws Exception {
        final State[] expected = isStartAfterFailAllowed()
                ? new State[]{LifeCycleStates.FAILED, LifeCycleStates.STOPPED}
                : new State[]{LifeCycleStates.STOPPED};
        if (getStateHolder().trySet(expected, LifeCycleStates.STARTING)) {
            Try.runnable(() -> {
                beginStart();
                doStart();
                getStateHolder().set(LifeCycleStates.STARTED);
                endStart();
            }).onCatch((th) -> {
                final Ref<Throwable> thRef = Ref.of(th);
                // Исключение, выброшенное из `handleFailure`, будет содержать исходное `th` в `getSupessed()`.
                if (handleFailure(thRef) == FailureAction.RETHROW) {
                    throw thRef.get();
                }
            }).run();
        } else {
            onStartRejected(getStateHolder().get(), expected.clone());
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Applicable only in the {@link LifeCycleStates#STARTED} state; in any other state &mdash; including
     * {@link LifeCycleStates#FAILED}, where releasing resources is {@link #onFailure(Ref)}'s
     * responsibility &mdash; the call is rejected by {@link #onStopRejected(State)}, which by default
     * throws {@link InvalidStateException} and changes nothing.
     * In an applicable state switches to {@link LifeCycleStates#STOPPING} and performs:
     * <ol>
     *     <li>{@link #onStopping()};
     *     <li>notification {@link LifeCycle.Listener#onStopping(LifeCycle)};
     *     <li>{@link #onStop()};
     *     <li>switch to {@link LifeCycleStates#STOPPED};
     *     <li>{@link #onStopped()};
     *     <li>notification {@link LifeCycle.Listener#onStopped(LifeCycle)}.
     * </ol>
     * The {@link LifeCycleStates#STOPPED} state is set before steps 5&ndash;6 run, so {@code start()} invoked
     * from {@link #onStopped()} or {@link LifeCycle.Listener#onStopped(LifeCycle)} is an ordinary restart
     * from the {@code STOPPED} state, not a reentrant call, and this {@code stop()} returns normally,
     * having completed its own transition.
     * A failure in a hook step (1, 3, 5) calls {@link #onFailure(Ref)}, notifies listeners via
     * {@link LifeCycle.Listener#onFailure(LifeCycle, Throwable)} and sets the state to
     * {@link LifeCycleStates#FAILED}. A failure in a notification step (2, 6) is routed by the
     * {@link Publisher}'s error handler: in {@link AbstractLifeCycle} and {@link AbstractSynchronizedLifeCycle}
     * it goes to {@code handleListenerError}, which by default restores the interrupt flag and logs the
     * error, so the transition completes as {@code STOPPED}; a handler that rethrows turns it into a
     * stop failure. This class itself has no publisher, so notification steps cannot fail here.
     *
     * @throws Exception the stop failure (possibly replaced by {@link #onFailure(Ref)}), if it returned
     *                   {@link FailureAction#RETHROW}, or an exception thrown during failure handling
     *                   (with the original failure added to it as suppressed).
     * @throws InvalidStateException the current state does not allow stopping; thrown by the default
     *                               {@link #onStopRejected(State)}, unless a subclass suppresses the
     *                               rejection (see above); unchecked.
     */
    @Override
    public void stop() throws Exception {
        if (getStateHolder().trySet(LifeCycleStates.STARTED, LifeCycleStates.STOPPING)) {
            Try.runnable(() -> {
                beginStop();
                doStop();
                getStateHolder().set(LifeCycleStates.STOPPED);
                endStop();
            }).onCatch((th) -> {
                final Ref<Throwable> thRef = Ref.of(th);
                // Исключение, выброшенное из `handleFailure`, будет содержать исходное `th` в `getSupessed()`.
                if (handleFailure(thRef) == FailureAction.RETHROW) {
                    throw thRef.get();
                }
            }).run();
        } else {
            onStopRejected(getStateHolder().get());
        }
    }

    /**
     * @throws Exception a thrown exception aborts the start procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void beginStart() throws Exception {
        onStarting();
        publish(listener -> listener.onStarting(this));
    }

    /**
     * @throws Exception a thrown exception aborts the start procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void doStart() throws Exception {
        onStart();
    }

    /**
     * @throws Exception a thrown exception aborts the start procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void endStart() throws Exception {
        onStarted();
        publish(listener -> listener.onStarted(this));
    }

    /**
     * Called at the beginning of {@link #start()}, in the {@link LifeCycleStates#STARTING} state,
     * before listeners are notified. Does nothing by default.
     *
     * @throws Exception a thrown exception aborts the start procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    protected void onStarting() throws Exception {
    }

    /**
     * Starts the object and its subordinate objects.
     * Called in the {@link LifeCycleStates#STARTING} state.
     *
     * @throws Exception if the object fails to start.
     */
    protected abstract void onStart() throws Exception;

    /**
     * Called after the object has started successfully, in the {@link LifeCycleStates#STARTED} state,
     * before listeners are notified. Does nothing by default.
     *
     * @throws Exception a thrown exception aborts the start procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    protected void onStarted() throws Exception {
    }

    /**
     *
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void beginStop() throws Exception {
        onStopping();
        publish(listener -> listener.onStopping(this));
    }

    /**
     * Called at the beginning of {@link #stop()}, in the {@link LifeCycleStates#STOPPING} state,
     * before listeners are notified. Does nothing by default.
     *
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    protected void onStopping() throws Exception {
    }

    /**
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void doStop() throws Exception {
        onStop();
    }

    /**
     * Stops the object and its subordinate objects.
     * Called in the {@link LifeCycleStates#STOPPING} state.
     *
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    protected abstract void onStop() throws Exception;

    /**
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    private void endStop() throws Exception {
        onStopped();
        publish(listener -> listener.onStopped(this));
    }

    /**
     * Called after the object has stopped successfully, in the {@link LifeCycleStates#STOPPED} state,
     * before listeners are notified. Does nothing by default.
     *
     * @throws Exception a thrown exception aborts the stop procedure and moves the object to the {@link LifeCycleStates#FAILED} state.
     */
    protected void onStopped() throws Exception {
    }

    /**
     * Handles a failure of {@link #start()} or {@link #stop()}: calls {@link #onFailure(Ref)},
     * notifies listeners and sets the {@link LifeCycleStates#FAILED} state. All three steps are
     * executed even if some of them fail; their exceptions are collected and thrown afterwards.
     * The {@code FAILED} state is set last, so that handlers can determine at which stage the failure occurred.
     * <p>
     * Throwing an exception from a method is a possible, but NOT desirable and NOT standard, situation.
     * <p>
     * Listeners receive the failure held by {@code thRef} after {@link #onFailure(Ref)} has returned,
     * i.e. the replacement, if {@code onFailure} has replaced it.
     *
     * @param thRef reference to the failure; {@link #onFailure(Ref)} may replace the value.
     * @return the action that defines whether the failure must be rethrown.
     */
    private FailureAction handleFailure(Ref<Throwable> thRef) {
        final Ref<FailureAction> action = Ref.of(FailureAction.RETHROW);
        ExceptionUtils.collectAndThrow(
                () -> action.set(Objects.requireNonNull(onFailure(thRef))),
                () -> publish(listener -> listener.onFailure(this, thRef.get())),
                () -> getStateHolder().set(LifeCycleStates.FAILED)
        );
        return action.get();
    }

    /**
     * Called when {@link #start()} or {@link #stop()} fails, before listeners are notified
     * and before the state is set to {@link LifeCycleStates#FAILED}.
     * <p>
     * The stage at which the failure occurred can be determined from {@code getStateHolder().get()}:
     * {@code STARTING}/{@code STOPPING} &mdash; in {@code onStarting}/{@code onStart} or
     * {@code onStopping}/{@code onStop} (or the corresponding notification);
     * {@code STARTED}/{@code STOPPED} &mdash; in {@link #onStarted()}/{@link #onStopped()}
     * or the corresponding notification.
     * <p>
     * The failure may be replaced (e.g. wrapped) via {@code thRef.set(...)}; {@code null} is not allowed.
     * The replacement is passed to {@link LifeCycle.Listener#onFailure(LifeCycle, Throwable)} and,
     * if {@link FailureAction#RETHROW} is returned, thrown from {@link #start()}/{@link #stop()}.
     * <p>
     * Throwing an exception from a method is a possible, but NOT desirable and NOT standard, situation.
     *
     * @param thRef reference to the failure (non-nullable).
     * @return the action that defines whether the failure must be rethrown (non-null);
     * {@link FailureAction#RETHROW} by default.
     */
    protected FailureAction onFailure(Ref<Throwable> thRef) {
        return FailureAction.RETHROW;
    }

    /**
     * Called by {@link #start()} instead of performing a start when {@link StateHolder#trySet} to
     * {@link LifeCycleStates#STARTING} failed: the current state does not allow starting.
     * By default throws {@link InvalidStateException}. An override may:
     * <ul>
     *     <li>return normally &mdash; the rejection is suppressed and {@code start()} returns as if it had
     *     performed the transition: the caller cannot tell a suppressed rejection from a completed start
     *     (e.g. a {@code start()} rejected while another transition is in {@code STARTING} returns before
     *     that transition completes);
     *     <li>throw an exception &mdash; it propagates from {@code start()} as-is, without failure handling
     *     or listener notification.
     * </ul>
     *
     * @param failingState the state read after the rejection; in the unsynchronized variant a concurrent
     *                     transition may have changed it between the failed {@code trySet} and this read.
     * @param expected     the states in which {@code start()} is applicable; {@code start()} passes a
     *                     shallow defensive copy of the array, so the hook may retain or mutate the
     *                     array itself, while the {@link State} instances remain the shared constants.
     * @throws Exception the exception to propagate from {@link #start()}.
     */
    protected void onStartRejected(State failingState, State[] expected) throws Exception {
        throw new InvalidStateException("The current state '" + failingState
                + "' is not expected by start(): expected one of " + Arrays.toString(expected) + ".");
    }

    /**
     * Called by {@link #stop()} instead of performing a stop when {@link StateHolder#trySet} from
     * {@link LifeCycleStates#STARTED} to {@link LifeCycleStates#STOPPING} failed: the current state
     * does not allow stopping.
     * By default throws {@link InvalidStateException}. An override may:
     * <ul>
     *     <li>return normally &mdash; the rejection is suppressed and {@code stop()} returns as if it had
     *     performed the transition: the caller cannot tell a suppressed rejection from a completed stop
     *     (e.g. a {@code stop()} invoked from {@code onStart()} is rejected in {@code STARTING}, returns
     *     silently and the object ends {@code STARTED});
     *     <li>throw an exception &mdash; it propagates from {@code stop()} as-is, without failure handling
     *     or listener notification.
     * </ul>
     *
     * @param failingState the state read after the rejection; in the unsynchronized variant a concurrent
     *                     transition may have changed it between the failed {@code trySet} and this read.
     * @throws Exception the exception to propagate from {@link #stop()}.
     */
    protected void onStopRejected(State failingState) throws Exception {
        throw new InvalidStateException("The current state '" + failingState
                + "' is not expected by stop(): expected " + LifeCycleStates.STARTED + ".");
    }

    /**
     * Delivers a notification to the registered {@link LifeCycle.Listener}s if {@link #getPublisher()}
     * is present; an object without a publisher notifies nobody.
     * <p>
     * How failures during delivery are handled is the {@link Publisher}'s responsibility: it routes them
     * to its error handler ({@link AbstractLifeCycle} and {@link AbstractSynchronizedLifeCycle} wire it
     * to {@code handleListenerError}, which logs without rethrowing). An exception that escapes the
     * publisher propagates to the caller and fails the running transition.
     *
     * @param action the notification to deliver to each listener.
     */
    private void publish(Consumer<Listener> action) {
        getPublisher().ifPresent(publisher -> publisher.publish(action));
    }

    /**
     * Checks that the current value of {@code stateHolder} is one of {@link #ALLOWED_INITIAL_STATES}
     * and returns the holder unchanged. Applied by {@link #LifeCycleBase(StateHolder)}, so every
     * subclass that passes a holder through the {@code super(...)} chain inherits the check.
     *
     * @param stateHolder the holder to check.
     * @return the same holder (non-null).
     * @throws IllegalArgumentException the current value is not one of {@link #ALLOWED_INITIAL_STATES}.
     */
    protected static StateHolder<State> validateInitialState(StateHolder<State> stateHolder) {
        final State initialState = stateHolder.get();
        if (!Arrays.asList(ALLOWED_INITIAL_STATES).contains(initialState)) {
            throw new IllegalArgumentException("The initial state '" + initialState
                    + "' is not supported: expected one of " + Arrays.toString(ALLOWED_INITIAL_STATES) + ".");
        }
        return stateHolder;
    }
}
