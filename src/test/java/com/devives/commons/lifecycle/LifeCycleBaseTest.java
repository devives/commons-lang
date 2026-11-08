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

import com.devives.commons.lang.ref.Ref;
import com.devives.commons.publisher.Publishers;
import com.devives.commons.state.InvalidStateException;
import com.devives.commons.state.State;
import com.devives.commons.state.StateFactory;
import com.devives.commons.state.StateHolder;
import com.devives.commons.state.StateHolderImpl;
import com.devives.commons.state.SynchronizedStateHolder;
import com.devives.commons.state.SynchronizedStateHolderImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

public class LifeCycleBaseTest {

    @Test
    public void start_failureWithDefaultAction_rethrowsAndMarksFailed() {
        final RuntimeException expected = new RuntimeException("start failed");
        final AbstractLifeCycle lifeCycle = new DefaultFailureLifeCycle(expected, null);

        final RuntimeException actual = Assertions.assertThrows(RuntimeException.class, lifeCycle::start);

        Assertions.assertSame(expected, actual);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_failureWithSuppressAction_marksFailedWithoutRethrow() throws Exception {
        final AbstractLifeCycle lifeCycle = new SuppressingFailureLifeCycle(new RuntimeException("start failed"), null);

        lifeCycle.start();

        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void stop_failureWithSuppressAction_marksFailedWithoutRethrow() throws Exception {
        final AbstractLifeCycle lifeCycle = new SuppressingFailureLifeCycle(null, new RuntimeException("stop failed"));

        lifeCycle.start();
        lifeCycle.stop();

        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_failureReplacedInOnFailure_rethrowsAndPublishesReplacement() {
        final RuntimeException original = new RuntimeException("start failed");
        final AbstractLifeCycle lifeCycle = new ReplacingFailureLifeCycle(original);
        final Ref<Throwable> published = Ref.ofNullable(null);
        lifeCycle.addListener(new LifeCycle.Listener() {
            @Override
            public void onFailure(LifeCycle object, Throwable throwable) {
                published.set(throwable);
            }
        });

        final IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class, lifeCycle::start);

        Assertions.assertSame(original, actual.getCause());
        Assertions.assertSame(actual, published.get());
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_afterFailureByDefault_restarts() throws Exception {
        final FailingOnceLifeCycle lifeCycle = new FailingOnceLifeCycle();
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        lifeCycle.start();

        Assertions.assertTrue(lifeCycle.isStarted());
        Assertions.assertEquals(2, lifeCycle.startCount);
    }

    @Test
    public void start_afterFailureDisallowedBySetter_throwsInvalidStateException() throws Exception {
        final FailingOnceLifeCycle lifeCycle = new FailingOnceLifeCycle();
        lifeCycle.setStartAfterFailAllowed(false);
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::start);

        Assertions.assertTrue(lifeCycle.isFailed());
        Assertions.assertEquals(1, lifeCycle.startCount);
    }

    @Test
    public void start_afterFailureDisallowedByOverriddenGetter_throwsInvalidStateException() throws Exception {
        final FailingOnceLifeCycle lifeCycle = new RestartForbiddingLifeCycle();
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::start);

        Assertions.assertTrue(lifeCycle.isFailed());
        Assertions.assertEquals(1, lifeCycle.startCount);
    }

    @Test
    public void start_whenAlreadyStarted_throwsInvalidStateException() throws Exception {
        final AbstractLifeCycle lifeCycle = new NoOpLifeCycle();
        lifeCycle.start();

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::start);

        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * Реентраный вызов {@code start()} из {@code onStart()} застает объект в {@code STARTING} —
     * переход считается неудачным и объект переходит в {@code FAILED}.
     */
    @Test
    public void start_reentrantFromOnStart_failsWithInvalidStateException() {
        final AbstractLifeCycle lifeCycle = new SelfStartingLifeCycle();

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::start);

        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void stop_whenNeverStarted_throwsInvalidStateException() {
        final AbstractLifeCycle lifeCycle = new NoOpLifeCycle();

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertTrue(lifeCycle.isStopped());
    }

    @Test
    public void stop_whenAlreadyStopped_throwsInvalidStateException() throws Exception {
        final AbstractLifeCycle lifeCycle = new NoOpLifeCycle();
        lifeCycle.start();
        lifeCycle.stop();

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertTrue(lifeCycle.isStopped());
    }

    @Test
    public void stop_whenFailed_throwsInvalidStateException() throws Exception {
        final AbstractLifeCycle lifeCycle = new FailingOnceLifeCycle();
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * Реентраный вызов {@code stop()} из {@code onStop()} застает объект в {@code STOPPING} —
     * переход считается неудачным и объект переходит в {@code FAILED}.
     */
    @Test
    public void stop_reentrantFromOnStop_failsWithInvalidStateException() throws Exception {
        final AbstractLifeCycle lifeCycle = new SelfStoppingLifeCycle();
        lifeCycle.start();

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * {@code FAILED} ставится последним шагом обработки падения, поэтому и хук
     * {@code onFailure}, и {@code Listener.onFailure} видят этап падения: при отказе
     * {@code onStart()} это {@code STARTING}.
     */
    @Test
    public void start_failureOnStart_hookAndListenerSeeStartingState() {
        final StateCapturingLifeCycle lifeCycle = new StateCapturingLifeCycle(new RuntimeException("start failed"), null);

        Assertions.assertThrows(RuntimeException.class, lifeCycle::start);

        Assertions.assertEquals(LifeCycleStates.STARTING, lifeCycle.stateInOnFailure);
        Assertions.assertEquals(LifeCycleStates.STARTING, lifeCycle.stateInListener);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * Симметрично остановке: при отказе {@code onStop()} и хук {@code onFailure},
     * и {@code Listener.onFailure} видят {@code STOPPING}.
     */
    @Test
    public void stop_failureOnStop_hookAndListenerSeeStoppingState() throws Exception {
        final StateCapturingLifeCycle lifeCycle = new StateCapturingLifeCycle(null, new RuntimeException("stop failed"));
        lifeCycle.start();

        Assertions.assertThrows(RuntimeException.class, lifeCycle::stop);

        Assertions.assertEquals(LifeCycleStates.STOPPING, lifeCycle.stateInOnFailure);
        Assertions.assertEquals(LifeCycleStates.STOPPING, lifeCycle.stateInListener);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * {@code stop()} после падения бросает {@link InvalidStateException}, не вызывая
     * {@code onStopping}/{@code onStop}: ресурсы уже освобождены в {@code onFailure},
     * повторный проход по ним — двойное освобождение.
     */
    @Test
    public void stop_afterFailure_throwsWithoutRunningStopHooks() throws Exception {
        final FailedStartLifeCycle lifeCycle = new FailedStartLifeCycle();
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertEquals(0, lifeCycle.stoppingCount);
        Assertions.assertEquals(0, lifeCycle.stopCount);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * Начальными могут быть только {@link LifeCycleStates#STARTED}, {@link LifeCycleStates#STOPPED}
     * и {@link LifeCycleStates#FAILED} — состояния, из которых применимы {@code start()}/{@code stop()};
     * принимаются и конструктором с состоянием, и конструктором с держателем.
     */
    @Test
    public void constructor_allowedInitialStatesAccepted() {
        final State[] states = {LifeCycleStates.STARTED, LifeCycleStates.STOPPED, LifeCycleStates.FAILED};
        for (State state : states) {
            Assertions.assertDoesNotThrow(() -> new NoOpLifeCycle(state));
            Assertions.assertDoesNotThrow(() -> new NoOpLifeCycleWithHolder(new StateHolderImpl<>(state)));
        }
    }

    /**
     * Переходные константы {@link LifeCycleStates#STARTING}/{@link LifeCycleStates#STOPPING}
     * в качестве начального состояния отвергаются: в свежесозданном объекте переход не может идти.
     */
    @Test
    public void constructor_transitionState_throwsIllegalArgumentException() {
        final State[] states = {LifeCycleStates.STARTING, LifeCycleStates.STOPPING};
        for (State state : states) {
            Assertions.assertThrows(IllegalArgumentException.class, () -> new NoOpLifeCycle(state));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> new NoOpLifeCycleWithHolder(new StateHolderImpl<>(state)));
        }
    }

    @Test
    public void constructor_foreignState_throwsIllegalArgumentException() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new NoOpLifeCycle(StateFactory.named("CUSTOM")));
    }

    @Test
    public void constructor_foreignStateInHolder_throwsIllegalArgumentException() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new NoOpLifeCycleWithHolder(new StateHolderImpl<>(StateFactory.named("CUSTOM"))));
    }

    /**
     * Конструкторы {@link AbstractSynchronizedLifeCycle} проверяют начальное состояние
     * так же, как конструкторы {@link AbstractLifeCycle}.
     */
    @Test
    public void synchronizedConstructor_initialStateValidation() {
        final State[] allowed = {LifeCycleStates.STARTED, LifeCycleStates.STOPPED, LifeCycleStates.FAILED};
        for (State state : allowed) {
            Assertions.assertDoesNotThrow(() -> new NoOpSynchronizedLifeCycle(state));
            Assertions.assertDoesNotThrow(
                    () -> new NoOpSynchronizedLifeCycle(new SynchronizedStateHolderImpl<>(state)));
        }
        final State[] rejected = {LifeCycleStates.STARTING, LifeCycleStates.STOPPING, StateFactory.named("CUSTOM")};
        for (State state : rejected) {
            Assertions.assertThrows(IllegalArgumentException.class, () -> new NoOpSynchronizedLifeCycle(state));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> new NoOpSynchronizedLifeCycle(new SynchronizedStateHolderImpl<>(state)));
        }
    }

    private static class NoOpLifeCycle extends AbstractLifeCycle {
        NoOpLifeCycle() {
        }

        NoOpLifeCycle(State initialState) {
            super(initialState);
        }

        @Override
        protected void onStart() throws Exception {
        }

        @Override
        protected void onStop() throws Exception {
        }
    }

    private static final class NoOpLifeCycleWithHolder extends AbstractLifeCycle {
        NoOpLifeCycleWithHolder(StateHolder<State> stateHolder) {
            super(stateHolder, Publishers.<LifeCycle.Listener>builder().build());
        }

        @Override
        protected void onStart() throws Exception {
        }

        @Override
        protected void onStop() throws Exception {
        }
    }

    private static final class NoOpSynchronizedLifeCycle extends AbstractSynchronizedLifeCycle {
        NoOpSynchronizedLifeCycle(State initialState) {
            super(initialState);
        }

        NoOpSynchronizedLifeCycle(SynchronizedStateHolder<State> stateHolder) {
            super(stateHolder, Publishers.<LifeCycle.Listener>builder().build());
        }

        @Override
        protected void onStart() throws Exception {
        }

        @Override
        protected void onStop() throws Exception {
        }
    }

    /**
     * Вызывает {@code start()} из {@code onStart()}.
     */
    private static final class SelfStartingLifeCycle extends NoOpLifeCycle {
        @Override
        protected void onStart() throws Exception {
            start();
        }
    }

    /**
     * Вызывает {@code stop()} из {@code onStop()}.
     */
    private static final class SelfStoppingLifeCycle extends NoOpLifeCycle {
        @Override
        protected void onStop() throws Exception {
            stop();
        }
    }

    @Test
    public void start_onFailureThrows_rethrowsFailureHandlingErrorWithOriginalSuppressed() {
        final RuntimeException original = new RuntimeException("start failed");
        final IllegalStateException cleanupFailure = new IllegalStateException("cleanup failed");
        final AbstractLifeCycle lifeCycle = new CleanupFailingLifeCycle(original, cleanupFailure);
        final Ref<Throwable> published = Ref.ofNullable(null);
        lifeCycle.addListener(new LifeCycle.Listener() {
            @Override
            public void onFailure(LifeCycle object, Throwable throwable) {
                published.set(throwable);
            }
        });

        final RuntimeException actual = Assertions.assertThrows(RuntimeException.class, lifeCycle::start);

        Assertions.assertSame(cleanupFailure, actual);
        Assertions.assertTrue(Arrays.asList(actual.getSuppressed()).contains(original),
                () -> Arrays.toString(actual.getSuppressed()));
        Assertions.assertSame(original, published.get());
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_onFailureRethrowsReceivedFailure_rethrowsItWithoutSelfSuppression() {
        final RuntimeException original = new RuntimeException("start failed");
        final AbstractLifeCycle lifeCycle = new RethrowingFailureLifeCycle(original);

        final RuntimeException actual = Assertions.assertThrows(RuntimeException.class, lifeCycle::start);

        Assertions.assertSame(original, actual);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_onFailureWrapsReceivedFailure_rethrowsWrapperWithoutCycle() {
        final RuntimeException original = new RuntimeException("start failed");
        final AbstractLifeCycle lifeCycle = new WrappingFailureLifeCycle(original);

        final IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class, lifeCycle::start);

        Assertions.assertSame(original, actual.getCause());
        Assertions.assertFalse(Arrays.asList(original.getSuppressed()).contains(actual),
                () -> Arrays.toString(original.getSuppressed()));
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    @Test
    public void start_failureListenerErrorRethrown_rethrowsItWithOriginalSuppressed() {
        final RuntimeException original = new RuntimeException("start failed");
        final RuntimeException listenerFailure = new RuntimeException("listener error handler failed");
        final AbstractLifeCycle lifeCycle = new RethrowingListenerErrorLifeCycle(original, listenerFailure);
        lifeCycle.addListener(new LifeCycle.Listener() {
            @Override
            public void onFailure(LifeCycle object, Throwable throwable) {
                throw new IllegalStateException("listener.onFailure failed");
            }
        });

        final RuntimeException actual = Assertions.assertThrows(RuntimeException.class, lifeCycle::start);

        Assertions.assertSame(listenerFailure, actual);
        Assertions.assertTrue(Arrays.asList(actual.getSuppressed()).contains(original),
                () -> Arrays.toString(actual.getSuppressed()));
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    private static class DefaultFailureLifeCycle extends AbstractLifeCycle {
        private final RuntimeException startFailure;
        private final RuntimeException stopFailure;

        private DefaultFailureLifeCycle(RuntimeException startFailure, RuntimeException stopFailure) {
            this.startFailure = startFailure;
            this.stopFailure = stopFailure;
        }

        @Override
        protected void onStart() {
            if (startFailure != null) {
                throw startFailure;
            }
        }

        @Override
        protected void onStop() {
            if (stopFailure != null) {
                throw stopFailure;
            }
        }
    }

    private static final class SuppressingFailureLifeCycle extends DefaultFailureLifeCycle {

        private SuppressingFailureLifeCycle(RuntimeException startFailure, RuntimeException stopFailure) {
            super(startFailure, stopFailure);
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            return FailureAction.SUPPRESS;
        }
    }

    private static final class ReplacingFailureLifeCycle extends DefaultFailureLifeCycle {

        private ReplacingFailureLifeCycle(RuntimeException startFailure) {
            super(startFailure, null);
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            thRef.set(new IllegalStateException("replaced", thRef.get()));
            return FailureAction.RETHROW;
        }
    }

    /**
     * Fails the first {@code onStart()} call (the failure is suppressed) and succeeds on the following ones.
     */
    private static class FailingOnceLifeCycle extends AbstractLifeCycle {
        private int startCount;

        @Override
        protected void onStart() {
            if (++startCount == 1) {
                throw new RuntimeException("first start failed");
            }
        }

        @Override
        protected void onStop() {
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            return FailureAction.SUPPRESS;
        }
    }

    private static final class RestartForbiddingLifeCycle extends FailingOnceLifeCycle {

        @Override
        protected boolean isStartAfterFailAllowed() {
            return false;
        }
    }

    /**
     * Бросает собственное исключение в {@code onFailure}, не связанное с исходным падением.
     */
    private static final class CleanupFailingLifeCycle extends DefaultFailureLifeCycle {
        private final RuntimeException cleanupFailure_;

        private CleanupFailingLifeCycle(RuntimeException startFailure, RuntimeException cleanupFailure) {
            super(startFailure, null);
            cleanupFailure_ = cleanupFailure;
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            throw cleanupFailure_;
        }
    }

    /**
     * Перебрасывает в {@code onFailure} то же самое исключение, которое получил.
     */
    private static final class RethrowingFailureLifeCycle extends DefaultFailureLifeCycle {

        private RethrowingFailureLifeCycle(RuntimeException startFailure) {
            super(startFailure, null);
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            throw (RuntimeException) thRef.get();
        }
    }

    /**
     * Бросает в {@code onFailure} обёртку полученного исключения.
     */
    private static final class WrappingFailureLifeCycle extends DefaultFailureLifeCycle {

        private WrappingFailureLifeCycle(RuntimeException startFailure) {
            super(startFailure, null);
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            throw new IllegalStateException(thRef.get());
        }
    }

    /**
     * Переопределяет {@code handleListenerError} так, чтобы он перебрасывал собственное исключение.
     */
    private static final class RethrowingListenerErrorLifeCycle extends DefaultFailureLifeCycle {
        private final RuntimeException listenerFailure_;

        private RethrowingListenerErrorLifeCycle(RuntimeException startFailure, RuntimeException listenerFailure) {
            super(startFailure, null);
            listenerFailure_ = listenerFailure;
        }

        @Override
        protected void handleListenerError(Throwable throwable) {
            throw listenerFailure_;
        }
    }

    /**
     * Запоминает текущее состояние в момент вызова хука {@code onFailure} и
     * {@code Listener.onFailure}.
     */
    private static final class StateCapturingLifeCycle extends DefaultFailureLifeCycle {
        private State stateInOnFailure;
        private State stateInListener;

        private StateCapturingLifeCycle(RuntimeException startFailure, RuntimeException stopFailure) {
            super(startFailure, stopFailure);
            addListener(new LifeCycle.Listener() {
                @Override
                public void onFailure(LifeCycle object, Throwable throwable) {
                    stateInListener = getStateHolder().get();
                }
            });
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            stateInOnFailure = getStateHolder().get();
            return FailureAction.RETHROW;
        }
    }

    /**
     * Падает на старте (падение подавляется), считает вызовы {@code onStopping}/{@code onStop}.
     */
    private static final class FailedStartLifeCycle extends AbstractLifeCycle {
        private int stoppingCount;
        private int stopCount;

        @Override
        protected void onStart() {
            throw new RuntimeException("start failed");
        }

        @Override
        protected void onStopping() {
            stoppingCount++;
        }

        @Override
        protected void onStop() {
            stopCount++;
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            return FailureAction.SUPPRESS;
        }
    }

}
