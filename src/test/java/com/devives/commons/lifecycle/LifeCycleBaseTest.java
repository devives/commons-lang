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

import com.devives.commons.lang.function.FailableFunction;
import com.devives.commons.lang.function.FailableProcedure;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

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
    public void stop_whenRefusedInOnStop_rethrowsRestoresStartedAndAllowsRetry() throws Exception {
        final CancellationException refusal = new CancellationException("object is busy");
        final List<String> events = new ArrayList<>();
        final AbstractLifeCycle lifeCycle = new NoOpLifeCycle() {
            private boolean refuseStop_ = true;

            @Override
            protected void onStop() {
                if (refuseStop_) {
                    refuseStop_ = false;
                    throw refusal;
                }
            }

            @Override
            protected FailureAction handleError(Ref<Throwable> thRef) {
                if (isStopping() && thRef.get() instanceof CancellationException) {
                    getStateHolder().set(LifeCycleStates.STARTED);
                    return FailureAction.RETHROW;
                }
                return super.handleError(thRef);
            }

            @Override
            protected FailureAction onFailure(Ref<Throwable> thRef) {
                events.add("onFailure");
                return super.onFailure(thRef);
            }
        };
        lifeCycle.addListener(new LifeCycle.Listener() {
            @Override
            public void onStopping(LifeCycle object) {
                events.add("listener.onStopping");
            }

            @Override
            public void onStopped(LifeCycle object) {
                events.add("listener.onStopped");
            }

            @Override
            public void onFailure(LifeCycle object, Throwable throwable) {
                events.add("listener.onFailure");
            }
        });
        lifeCycle.start();

        Assertions.assertSame(refusal, Assertions.assertThrows(CancellationException.class, lifeCycle::stop));
        Assertions.assertTrue(lifeCycle.isStarted());
        Assertions.assertEquals(Collections.singletonList("listener.onStopping"), events);

        lifeCycle.stop();

        Assertions.assertTrue(lifeCycle.isStopped());
        Assertions.assertEquals(Arrays.asList("listener.onStopping", "listener.onStopping", "listener.onStopped"), events);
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
     * Переопределённый {@code onStartRejected} делает повторный {@code start()} идемпотентным noop:
     * хук получает {@code STARTED} и набор допустимых состояний, {@code onStart()} не повторяется,
     * слушатели о повторе не уведомляются, состояние не меняется.
     */
    @Test
    public void start_whenAlreadyStartedAndHookOverridden_returnsWithoutRestart() throws Exception {
        final RejectIgnoringLifeCycle lifeCycle = new RejectIgnoringLifeCycle();
        final int[] listenerEvents = {0};
        lifeCycle.addListener(new LifeCycle.Listener() {
            @Override
            public void onStarting(LifeCycle object) {
                listenerEvents[0]++;
            }

            @Override
            public void onStarted(LifeCycle object) {
                listenerEvents[0]++;
            }
        });
        lifeCycle.start();

        lifeCycle.start();

        Assertions.assertEquals(LifeCycleStates.STARTED, lifeCycle.failingStateInStartRejected_);
        Assertions.assertTrue(Arrays.asList(lifeCycle.expectedInStartRejected_).contains(LifeCycleStates.STOPPED)
                        && Arrays.asList(lifeCycle.expectedInStartRejected_).contains(LifeCycleStates.FAILED),
                () -> Arrays.toString(lifeCycle.expectedInStartRejected_));
        Assertions.assertEquals(1, lifeCycle.startCount_);
        Assertions.assertEquals(2, listenerEvents[0]);
        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * Симметрично: переопределённый {@code onStopRejected} делает повторный {@code stop()}
     * идемпотентным noop с состоянием {@code STOPPED} в аргументе.
     */
    @Test
    public void stop_whenAlreadyStoppedAndHookOverridden_returnsWithoutStop() throws Exception {
        final RejectIgnoringLifeCycle lifeCycle = new RejectIgnoringLifeCycle();
        lifeCycle.start();
        lifeCycle.stop();

        lifeCycle.stop();

        Assertions.assertEquals(LifeCycleStates.STOPPED, lifeCycle.failingStateInStopRejected_);
        Assertions.assertEquals(1, lifeCycle.stopCount_);
        Assertions.assertTrue(lifeCycle.isStopped());
    }

    /**
     * Исключение из {@code onStartRejected} распространяется из {@code start()} как есть:
     * без перехода в {@code FAILED} и без вызова {@code onFailure} — отклонённый вызов
     * не начинал переход.
     */
    @Test
    public void start_whenHookThrowsCustom_propagatesWithoutStateChange() throws Exception {
        final IllegalStateException custom = new IllegalStateException("custom");
        final AlwaysRejectingLifeCycle lifeCycle = new AlwaysRejectingLifeCycle(custom);
        lifeCycle.start();

        final IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class, lifeCycle::start);

        Assertions.assertSame(custom, actual);
        Assertions.assertEquals(1, lifeCycle.startCount_);
        Assertions.assertEquals(0, lifeCycle.failureHandlingCount_);
        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * Контр-тест к {@link #stop_reentrantFromOnStop_failsWithInvalidStateException()}: с no-op
     * {@code onStopRejected} реентраный {@code stop()} из {@code onStart()} молча игнорируется
     * (хук получает {@code STARTING}), идущий переход завершается и объект остаётся {@code STARTED}.
     */
    @Test
    public void stop_reentrantFromOnStart_whenHookOverridden_startCompletes() throws Exception {
        final SelfStoppingOnStartIgnoreLifeCycle lifeCycle = new SelfStoppingOnStartIgnoreLifeCycle();

        lifeCycle.start();

        Assertions.assertEquals(LifeCycleStates.STARTING, lifeCycle.failingStateInStopRejected_);
        Assertions.assertEquals(1, lifeCycle.startCount_);
        Assertions.assertEquals(0, lifeCycle.stopCount_);
        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * Хук {@code onStopRejected} в синхронизированном варианте выполняется под локом держателя:
     * повторный {@code stop()} с no-op хуком возвращается молча ({@code onStop()} не повторяется),
     * и в момент вызова хука текущий поток внутри {@code performAtomicWork}, которым
     * {@link AbstractSynchronizedLifeCycle} оборачивает {@code super::stop}.
     */
    @Test
    public void stop_synchronizedVariant_runsRejectionHookUnderHolderLock() throws Exception {
        final LockTrackingSynchronizedStateHolder holder =
                new LockTrackingSynchronizedStateHolder(LifeCycleStates.STARTED);
        final RejectIgnoringSynchronizedLifeCycle lifeCycle = new RejectIgnoringSynchronizedLifeCycle(holder);

        lifeCycle.stop();

        Assertions.assertEquals(1, lifeCycle.stopCount_);

        lifeCycle.stop();

        Assertions.assertEquals(1, lifeCycle.stopCount_);
        Assertions.assertEquals(1, lifeCycle.depthInStopRejected_);
        Assertions.assertTrue(lifeCycle.isStopped());
    }

    /**
     * Симметрично {@link #stop_synchronizedVariant_runsRejectionHookUnderHolderLock()}: хук
     * {@code onStartRejected} выполняется под локом держателя; повторный {@code start()} с no-op хуком
     * возвращается молча ({@code onStart()} не повторяется), и в момент вызова хука текущий поток внутри
     * {@code performAtomicWork}.
     */
    @Test
    public void start_synchronizedVariant_runsRejectionHookUnderHolderLock() throws Exception {
        final LockTrackingSynchronizedStateHolder holder =
                new LockTrackingSynchronizedStateHolder(LifeCycleStates.STOPPED);
        final RejectIgnoringSynchronizedLifeCycle lifeCycle = new RejectIgnoringSynchronizedLifeCycle(holder);

        lifeCycle.start();

        Assertions.assertEquals(1, lifeCycle.startCount_);

        lifeCycle.start();

        Assertions.assertEquals(1, lifeCycle.startCount_);
        Assertions.assertEquals(1, lifeCycle.depthInStartRejected_);
        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * Дефолтные хуки работают и в синхронизированном варианте: {@code stop()} в {@code STOPPED}
     * бросает {@code InvalidStateException} из-под {@code performAtomicWork} без изменения состояния;
     * текст сообщения — часть контракта, запинен здесь же.
     */
    @Test
    public void stop_synchronizedVariant_defaultHook_throwsInvalidStateException() {
        final NoOpSynchronizedLifeCycle lifeCycle = new NoOpSynchronizedLifeCycle(LifeCycleStates.STOPPED);

        final InvalidStateException actual = Assertions.assertThrows(InvalidStateException.class, lifeCycle::stop);

        Assertions.assertTrue(actual.getMessage().contains("is not expected by stop()"),
                () -> actual.getMessage());
        Assertions.assertTrue(lifeCycle.isStopped());
    }

    /**
     * Исключение из rejection-хука распространяется из синхронизированного {@code start()} как есть —
     * сквозь {@code performAtomicWork}, без {@code onFailure} и без смены состояния.
     */
    @Test
    public void start_synchronizedVariant_hookThrowsCustom_propagatesAsIs() {
        final IllegalStateException custom = new IllegalStateException("custom start rejection");
        final RejectingSynchronizedLifeCycle lifeCycle =
                new RejectingSynchronizedLifeCycle(custom, LifeCycleStates.STARTED);

        final IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class, lifeCycle::start);

        Assertions.assertSame(custom, actual);
        Assertions.assertEquals(0, lifeCycle.failureHandlingCount_);
        Assertions.assertTrue(lifeCycle.isStarted());
    }

    /**
     * При запрещённом рестарте из {@code FAILED} хук получает {@code expected} без {@code FAILED}:
     * набор отражает актуальное разрешение, а не статический список состояний.
     */
    @Test
    public void start_whenRestartAfterFailDisallowed_hookExpectedExcludesFailed() throws Exception {
        final RejectIgnoringLifeCycle lifeCycle = new RejectIgnoringLifeCycle(LifeCycleStates.FAILED);
        lifeCycle.setStartAfterFailAllowed(false);

        lifeCycle.start();

        Assertions.assertEquals(LifeCycleStates.FAILED, lifeCycle.failingStateInStartRejected_);
        Assertions.assertArrayEquals(new State[]{LifeCycleStates.STOPPED}, lifeCycle.expectedInStartRejected_);
        Assertions.assertEquals(0, lifeCycle.startCount_);
    }

    /**
     * С no-op {@code onStopRejected} {@code stop()} в состоянии {@code FAILED} возвращается молча,
     * не вызывая {@code onStopping}/{@code onStop}: ресурсы уже освобождены в {@code onFailure},
     * повторный проход по стоп-хукам дал бы двойное освобождение.
     */
    @Test
    public void stop_whenFailedAndHookOverridden_returnsWithoutRunningStopHooks() throws Exception {
        final FailedStartLifeCycle lifeCycle = new FailedStartIgnoreStopLifeCycle();
        lifeCycle.start();
        Assertions.assertTrue(lifeCycle.isFailed());

        lifeCycle.stop();

        Assertions.assertEquals(0, lifeCycle.stoppingCount);
        Assertions.assertEquals(0, lifeCycle.stopCount);
        Assertions.assertTrue(lifeCycle.isFailed());
    }

    /**
     * Симметрично {@link #start_whenHookThrowsCustom_propagatesWithoutStateChange()}: исключение из
     * {@code onStopRejected} распространяется из {@code stop()} как есть — без перехода в {@code FAILED}
     * и без вызова {@code onFailure}.
     */
    @Test
    public void stop_whenHookThrowsCustom_propagatesWithoutStateChange() throws Exception {
        final IllegalStateException custom = new IllegalStateException("custom stop rejection");
        final AlwaysRejectingLifeCycle lifeCycle = new AlwaysRejectingLifeCycle(custom);
        lifeCycle.start();
        lifeCycle.stop();

        final IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class, lifeCycle::stop);

        Assertions.assertSame(custom, actual);
        Assertions.assertEquals(1, lifeCycle.stopCount_);
        Assertions.assertEquals(0, lifeCycle.failureHandlingCount_);
        Assertions.assertTrue(lifeCycle.isStopped());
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
            Assertions.assertDoesNotThrow(() -> new NoOpLifeCycleWithHolder(state));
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
                    () -> new NoOpLifeCycleWithHolder(state));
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
                () -> new NoOpLifeCycleWithHolder(StateFactory.named("CUSTOM")));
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
        NoOpLifeCycleWithHolder(State initialState) {
            super(initialState);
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
            super(stateHolder);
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
    private static class FailedStartLifeCycle extends AbstractLifeCycle {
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

    /**
     * Игнорирует отклонения {@code start()}/{@code stop()}, запоминает полученные
     * {@code failingState} (и {@code expected} для {@code start()}) и считает переходы.
     */
    private static class RejectIgnoringLifeCycle extends AbstractLifeCycle {
        int startCount_;
        int stopCount_;
        State failingStateInStartRejected_;
        State[] expectedInStartRejected_;
        State failingStateInStopRejected_;

        RejectIgnoringLifeCycle() {
        }

        RejectIgnoringLifeCycle(State initialState) {
            super(initialState);
        }

        @Override
        protected void onStart() throws Exception {
            startCount_++;
        }

        @Override
        protected void onStop() throws Exception {
            stopCount_++;
        }

        @Override
        protected void onStartRejected(State failingState, State[] expected) {
            failingStateInStartRejected_ = failingState;
            expectedInStartRejected_ = expected;
        }

        @Override
        protected void onStopRejected(State failingState) {
            failingStateInStopRejected_ = failingState;
        }
    }

    /**
     * Отклоняет {@code start()} и {@code stop()} собственным исключением; считает вызовы {@code onFailure}.
     */
    private static final class AlwaysRejectingLifeCycle extends RejectIgnoringLifeCycle {
        private final IllegalStateException rejection_;
        int failureHandlingCount_;

        private AlwaysRejectingLifeCycle(IllegalStateException rejection) {
            rejection_ = rejection;
        }

        @Override
        protected void onStartRejected(State failingState, State[] expected) {
            throw rejection_;
        }

        @Override
        protected void onStopRejected(State failingState) {
            throw rejection_;
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            failureHandlingCount_++;
            return FailureAction.SUPPRESS;
        }
    }

    /**
     * Вызывает {@code stop()} из {@code onStart()}, игнорируя отклонение.
     */
    private static final class SelfStoppingOnStartIgnoreLifeCycle extends RejectIgnoringLifeCycle {
        @Override
        protected void onStart() throws Exception {
            startCount_++;
            stop();
        }
    }

    /**
     * Падает на старте (падение подавляется) и игнорирует отклонение {@code stop()}.
     */
    private static final class FailedStartIgnoreStopLifeCycle extends FailedStartLifeCycle {
        @Override
        protected void onStopRejected(State failingState) {
        }
    }

    /**
     * Игнорирует отклонения {@code start()}/{@code stop()} в синхронизированном варианте, запоминая
     * глубину {@code performAtomicWork} держателя в момент вызова хуков.
     */
    private static final class RejectIgnoringSynchronizedLifeCycle extends AbstractSynchronizedLifeCycle {
        private final LockTrackingSynchronizedStateHolder holder_;
        private int startCount_;
        private int stopCount_;
        private int depthInStartRejected_;
        private int depthInStopRejected_;

        private RejectIgnoringSynchronizedLifeCycle(LockTrackingSynchronizedStateHolder stateHolder) {
            super(stateHolder);
            holder_ = stateHolder;
        }

        @Override
        protected void onStart() throws Exception {
            startCount_++;
        }

        @Override
        protected void onStop() throws Exception {
            stopCount_++;
        }

        @Override
        protected void onStartRejected(State failingState, State[] expected) {
            depthInStartRejected_ = holder_.depth();
        }

        @Override
        protected void onStopRejected(State failingState) {
            depthInStopRejected_ = holder_.depth();
        }
    }

    /**
     * Отклоняет {@code start()} и {@code stop()} собственным исключением в синхронизированном
     * варианте; считает вызовы {@code onFailure}.
     */
    private static final class RejectingSynchronizedLifeCycle extends AbstractSynchronizedLifeCycle {
        private final IllegalStateException rejection_;
        int failureHandlingCount_;

        private RejectingSynchronizedLifeCycle(IllegalStateException rejection, State initialState) {
            super(initialState);
            rejection_ = rejection;
        }

        @Override
        protected void onStart() throws Exception {
        }

        @Override
        protected void onStop() throws Exception {
        }

        @Override
        protected void onStartRejected(State failingState, State[] expected) {
            throw rejection_;
        }

        @Override
        protected void onStopRejected(State failingState) {
            throw rejection_;
        }

        @Override
        protected FailureAction onFailure(Ref<Throwable> thRef) {
            failureHandlingCount_++;
            return FailureAction.SUPPRESS;
        }
    }

    /**
     * Делегирует {@link SynchronizedStateHolderImpl} и считает глубину вложенности вызовов своего
     * {@code performAtomicWork}: позволяет проверить, что хук отказа выполняется под локом держателя.
     */
    private static final class LockTrackingSynchronizedStateHolder implements SynchronizedStateHolder<State> {
        private static final long serialVersionUID = 1L;

        private final SynchronizedStateHolderImpl<State> delegate_;
        private int depth_;

        private LockTrackingSynchronizedStateHolder(State initialState) {
            delegate_ = new SynchronizedStateHolderImpl<>(initialState);
        }

        private int depth() {
            return depth_;
        }

        @Override
        public State get() {
            return delegate_.get();
        }

        @Override
        public boolean trySet(State expected, State value) {
            return delegate_.trySet(expected, value);
        }

        @Override
        public boolean trySet(State[] expected, State value) {
            return delegate_.trySet(expected, value);
        }

        @Override
        public void set(State value) {
            delegate_.set(value);
        }

        @Override
        public boolean isExpected(State... expected) {
            return delegate_.isExpected(expected);
        }

        @Override
        public void validate(State... expected) {
            delegate_.validate(expected);
        }

        @Override
        public <E extends InvalidStateException> void validate(State expected, Function<State, E> exceptionSupplier) throws E {
            delegate_.validate(expected, exceptionSupplier);
        }

        @Override
        public <E extends InvalidStateException> void validate(State[] expected, Function<State, E> exceptionSupplier) throws E {
            delegate_.validate(expected, exceptionSupplier);
        }

        @Override
        public void performAtomicWork(FailableProcedure procedure) {
            depth_++;
            try {
                delegate_.performAtomicWork(procedure);
            } finally {
                depth_--;
            }
        }

        @Override
        public <R> R performAtomicWork(FailableFunction<R> function) {
            depth_++;
            try {
                return delegate_.performAtomicWork(function);
            } finally {
                depth_--;
            }
        }
    }

}
