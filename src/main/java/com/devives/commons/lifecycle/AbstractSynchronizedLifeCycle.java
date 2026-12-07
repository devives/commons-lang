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
import com.devives.commons.listener.ListenersBuilder;
import com.devives.commons.publisher.Publisher;
import com.devives.commons.publisher.Publishers;
import com.devives.commons.state.State;
import com.devives.commons.state.SynchronizedStateHolder;
import com.devives.commons.state.SynchronizedStateHolderImpl;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Base life cycle implementation that runs {@code start()} and {@code stop()} under the lock
 * of its {@link SynchronizedStateHolder}.
 * <p>
 * The contract for subclasses is the same as in {@link AbstractLifeCycle}; the lock serializes
 * concurrent transitions, and the monitor is reentrant, so a nested {@code start()}/{@code stop()}
 * from a hook or listener either performs its own transition (in a state that allows it) or is
 * rejected, as in the unsynchronized variant: the rejection hooks {@code onStartRejected(State, State[])}/
 * {@code onStopRejected(State)} also run under this lock; returning from a hook suppresses the rejection
 * ({@code start()}/{@code stop()} return as if the transition had run), throwing propagates from it as-is.
 */
@SuppressWarnings("serial")
public abstract class AbstractSynchronizedLifeCycle extends LifeCycleBase {

    private final Publisher<Listener> publisher_ = Publishers.<Listener>builder()
            .listeners(ListenersBuilder::setSynchronized)
            .setIndependentDelivery()
            .setErrorHandler(this::handleListenerError)
            .build();

    /**
     * Creates a life cycle object in the {@link LifeCycleStates#STOPPED} state.
     */
    public AbstractSynchronizedLifeCycle() {
        this(LifeCycleStates.STOPPED);
    }

    /**
     * Creates a life cycle object in the specified state, with a {@link SynchronizedStateHolderImpl}
     * and a publisher with synchronized listeners that delivers events to listeners independently.
     *
     * @param initialState the initial state, one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     * @throws IllegalArgumentException the state is not one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     */
    public AbstractSynchronizedLifeCycle(State initialState) {
        this(new SynchronizedStateHolderImpl<>(initialState));
    }

    /**
     * Creates a life cycle object with the internal publisher.
     *
     * @param stateHolder holder of the current state; its current value is used as the initial state,
     *                    one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     * @throws IllegalArgumentException the current value of the holder is not one of
     *                                  {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     */
    public AbstractSynchronizedLifeCycle(SynchronizedStateHolder<State> stateHolder) {
        super(stateHolder);
    }

    @Override
    protected SynchronizedStateHolder<State> getStateHolder() {
        return (SynchronizedStateHolder<State>) super.getStateHolder();
    }

    /**
     * {@inheritDoc}
     *
     * @return the internal publisher with synchronized listeners.
     */
    @Override
    protected Optional<Publisher<Listener>> getPublisher() {
        return Optional.of(publisher_);
    }

    /**
     * Handles an exception thrown by a {@link LifeCycle.Listener} or by the {@link Publisher} while notifying listeners.
     * <p>
     * By default restores the interrupt flag for {@link InterruptedException} and logs the error;
     * the life cycle operation continues. An override may throw a {@link RuntimeException} to abort
     * the operation and move the object to the {@link LifeCycleStates#FAILED} state.
     *
     * @param throwable the exception thrown during notification.
     */
    protected void handleListenerError(Throwable throwable) {
        ExceptionUtils.restoreInterruptIfIsInterruptedException(throwable);
        Logger.getLogger(getClass().getName()).log(Level.SEVERE, throwable, () -> "Listener of " + getClass().getName() + " failed");
    }

    @Override
    public void start() throws Exception {
        getStateHolder().performAtomicWork(super::start);
    }

    @Override
    public void stop() throws Exception {
        getStateHolder().performAtomicWork(super::stop);
    }

}
