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
import com.devives.commons.publisher.Publisher;
import com.devives.commons.publisher.Publishers;
import com.devives.commons.state.State;
import com.devives.commons.state.StateHolder;
import com.devives.commons.state.StateHolderImpl;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Base life cycle implementation without synchronization.
 * <p>
 * Contract for subclasses: {@code start()} is applicable only in the {@link LifeCycleStates#STOPPED} state
 * (or {@link LifeCycleStates#FAILED} when restart after a failure is allowed), {@code stop()} only in the
 * {@link LifeCycleStates#STARTED} state; in any other state the call is rejected &mdash; by default it throws
 * {@link com.devives.commons.state.InvalidStateException} and changes nothing; a subclass may customize the
 * rejection by overriding {@code onStartRejected(State, State[])}/{@code onStopRejected(State)}: returning
 * from the hook suppresses the rejection ({@code start()}/{@code stop()} return as if the transition had
 * run), throwing propagates from it as-is. On a failure of either
 * operation the protected hook {@code onFailure(Ref)} is called before the state is set to
 * {@link LifeCycleStates#FAILED} &mdash; resources acquired before the failure must be released there,
 * because {@code stop()} is not applicable in the {@code FAILED} state. A hook failure fails the
 * transition; an exception thrown by a listener goes to {@code handleListenerError(Throwable)} and by
 * default does not fail it.
 */
@SuppressWarnings("serial")
public abstract class AbstractLifeCycle extends LifeCycleBase {

    private final Publisher<Listener> publisher_ = Publishers.<Listener>builder()
            .setIndependentDelivery()
            .setErrorHandler(this::handleListenerError)
            .build();

    /**
     * Creates a life cycle object in the {@link LifeCycleStates#STOPPED} state.
     */
    public AbstractLifeCycle() {
        this(LifeCycleStates.STOPPED);
    }

    /**
     * Creates a life cycle object in the specified state, with a {@link StateHolderImpl}
     * and a publisher that delivers events to listeners independently.
     *
     * @param initialState the initial state, one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     * @throws IllegalArgumentException the state is not one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     */
    public AbstractLifeCycle(State initialState) {
        this(new StateHolderImpl<>(initialState));
    }

    /**
     * Creates a life cycle object with the internal publisher.
     *
     * @param stateHolder holder of the current state; its current value is used as the initial state,
     *                    one of {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     * @throws IllegalArgumentException the current value of the holder is not one of
     *                                  {@link LifeCycleBase#ALLOWED_INITIAL_STATES}.
     */
    public AbstractLifeCycle(StateHolder<State> stateHolder) {
        super(stateHolder);
    }

    /**
     * {@inheritDoc}
     *
     * @return the internal publisher that delivers events to listeners independently.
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

}
