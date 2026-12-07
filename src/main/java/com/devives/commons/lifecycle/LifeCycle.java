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

import com.devives.commons.state.InvalidStateException;

/**
 * Interface of an object with a life cycle.
 */
public interface LifeCycle {

    /**
     * Starts the component. Applicable when the component is stopped (the implementations of this package
     * also accept the {@link LifeCycleStates#FAILED} state when restart after a failure is allowed);
     * in any other state &mdash; including a transition already in progress &mdash; the call is rejected:
     * by default {@link InvalidStateException} is thrown and nothing changes, so {@code start()} is not
     * silently ignored. Implementations extending {@link AbstractLifeCycle} or
     * {@link AbstractSynchronizedLifeCycle} let a subclass customize the rejection by overriding
     * {@code onStartRejected}/{@code onStopRejected}.
     *
     * @throws Exception             if the component fails to start.
     * @throws InvalidStateException if the current state does not allow starting; thrown by default,
     *                               unless a subclass suppresses the rejection (unchecked).
     */
    void start() throws Exception;

    /**
     * Stops the component.
     * The component may wait for current activities to complete
     * normally, but it can be interrupted.
     * Applicable only when the component is started; in any other state &mdash; including
     * {@link LifeCycleStates#FAILED} and a transition already in progress &mdash; the call is rejected:
     * by default {@link InvalidStateException} is thrown and nothing changes, so {@code stop()} is not
     * silently ignored. Implementations extending {@link AbstractLifeCycle} or
     * {@link AbstractSynchronizedLifeCycle} let a subclass customize the rejection by overriding
     * {@code onStartRejected}/{@code onStopRejected}.
     *
     * @throws Exception             if the component fails to stop.
     * @throws InvalidStateException if the current state does not allow stopping; thrown by default,
     *                               unless a subclass suppresses the rejection (unchecked).
     */
    void stop() throws Exception;



    /**
     * Listener.
     * A listener for Lifecycle events.
     */
    interface Listener extends java.util.EventListener {

        /**
         * Called at the beginning of {@code start()}, in the {@link LifeCycleStates#STARTING} state. Does nothing by default.
         *
         * @param object the life cycle object.
         */
        default void onStarting(LifeCycle object) {

        }

        /**
         * Called when the object has started, in the {@link LifeCycleStates#STARTED} state. Does nothing by default.
         *
         * @param object the life cycle object.
         */
        default void onStarted(LifeCycle object) {

        }

        /**
         * Called when {@code start()} or {@code stop()} fails, before the state is set to {@link LifeCycleStates#FAILED}. Does nothing by default.
         *
         * @param object the life cycle object.
         * @param throwable the failure.
         */
        default void onFailure(LifeCycle object, Throwable throwable) {

        }

        /**
         * Called at the beginning of {@code stop()}, in the {@link LifeCycleStates#STOPPING} state. Does nothing by default.
         *
         * @param object the life cycle object.
         */
        default void onStopping(LifeCycle object) {

        }

        /**
         * Called when the object has stopped, in the {@link LifeCycleStates#STOPPED} state. Does nothing by default.
         *
         * @param object the life cycle object.
         */
        default void onStopped(LifeCycle object) {

        }
    }

}
