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

import com.devives.commons.publisher.Publisher;
import com.devives.commons.publisher.Publishers;
import com.devives.commons.state.State;
import com.devives.commons.state.StateHolder;
import com.devives.commons.state.StateHolderImpl;

import java.util.Arrays;

/**
 * Base life cycle implementation without synchronization.
 * <p>
 * Contract for subclasses: {@code start()} is applicable only in the {@link LifeCycleStates#STOPPED} state
 * (or {@link LifeCycleStates#FAILED} when restart after a failure is allowed), {@code stop()} only in the
 * {@link LifeCycleStates#STARTED} state; in any other state the call throws
 * {@link com.devives.commons.state.InvalidStateException} and changes nothing. On a failure of either
 * operation the protected hook {@code onFailure(Ref)} is called before the state is set to
 * {@link LifeCycleStates#FAILED} &mdash; resources acquired before the failure must be released there,
 * because {@code stop()} is not applicable in the {@code FAILED} state. A hook failure fails the
 * transition; an exception thrown by a listener goes to {@code handleListenerError(Throwable)} and by
 * default does not fail it.
 */
public abstract class AbstractLifeCycle extends LifeCycleBase {
    private static final long serialVersionUID = 1L;

    /**
     * The allowed initial states.
     */
    static final State[] ALLOWED_INITIAL_STATES = {
            LifeCycleStates.STARTED,
            LifeCycleStates.STOPPED, LifeCycleStates.FAILED
    };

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
     * @param initialState the initial state, one of {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES}.
     * @throws IllegalArgumentException the state is not one of {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES}.
     */
    public AbstractLifeCycle(State initialState) {
        this(new StateHolderImpl<>(initialState),
                Publishers.<Listener>builder()
                        .setIndependentDelivery()
                        .build());
    }

    /**
     * Creates a life cycle object.
     *
     * @param stateHolder holder of the current state; its current value is used as the initial state,
     *                    one of {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES}.
     * @param publisher   publisher used to notify registered {@link LifeCycle.Listener}s.
     * @throws IllegalArgumentException the current value of the holder is not one of
     *                                  {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES}.
     */
    public AbstractLifeCycle(StateHolder<State> stateHolder, Publisher<Listener> publisher) {
        super(validateInitialState(stateHolder), publisher);
    }

    /**
     * Checks that the current value of {@code stateHolder} is one of
     * {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES} and returns the holder unchanged, so that the
     * check can be made in a {@code super(...)} call. Shared with {@link AbstractSynchronizedLifeCycle},
     * whose constructors apply the same contract.
     *
     * @param stateHolder the holder to check.
     * @return the same holder (non-null).
     * @throws IllegalArgumentException the current value is not one of
     *                                  {@link AbstractLifeCycle#ALLOWED_INITIAL_STATES}.
     */
    static StateHolder<State> validateInitialState(StateHolder<State> stateHolder) {
        final State initialState = stateHolder.get();
        if (!Arrays.asList(ALLOWED_INITIAL_STATES).contains(initialState)) {
            throw new IllegalArgumentException("The initial state '" + initialState
                    + "' is not supported: expected one of " + Arrays.toString(ALLOWED_INITIAL_STATES) + ".");
        }
        return stateHolder;
    }
}
