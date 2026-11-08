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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

public class DefaultLifeCycleContainerTest {

    @Test
    public void startStop_itemsStartedInInsertionOrderAndStoppedInReverseOrder() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();
        final RecordingLifeCycle item1 = new RecordingLifeCycle("item1", events);
        final RecordingLifeCycle item2 = new RecordingLifeCycle("item2", events);
        final RecordingLifeCycle item3 = new RecordingLifeCycle("item3", events);

        container.addItem(item1);
        container.addItem(item2);
        container.addItem(item3);

        container.start();
        container.stop();

        Assertions.assertEquals(6, events.size());
        Assertions.assertEquals("start:item1", events.get(0));
        Assertions.assertEquals("start:item2", events.get(1));
        Assertions.assertEquals("start:item3", events.get(2));
        Assertions.assertEquals("stop:item3", events.get(3));
        Assertions.assertEquals("stop:item2", events.get(4));
        Assertions.assertEquals("stop:item1", events.get(5));
        Assertions.assertTrue(item1.isStopped());
        Assertions.assertTrue(item2.isStopped());
        Assertions.assertTrue(item3.isStopped());
    }

    @Test
    public void addItem_startedContainer_itemStartedImmediately() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();

        container.start();

        final RecordingLifeCycle item = new RecordingLifeCycle("item1", events);
        container.addItem(item);

        Assertions.assertTrue(item.isStarted());
        Assertions.assertEquals(1, events.size());
        Assertions.assertEquals("start:item1", events.get(0));
        Assertions.assertTrue(container.getItems().contains(item));
    }

    @Test
    public void removeItem_startedContainer_itemStoppedAndRemoved() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();
        final RecordingLifeCycle item = new RecordingLifeCycle("item1", events);
        container.addItem(item);
        container.start();

        container.removeItem(item);

        Assertions.assertFalse(container.getItems().contains(item));
        Assertions.assertEquals(2, events.size());
        Assertions.assertEquals("start:item1", events.get(0));
        Assertions.assertEquals("stop:item1", events.get(1));
        Assertions.assertTrue(item.isStopped());
    }

    @Test
    public void removeItem_stoppedContainer_itemRemovedWithoutLifecycleCalls() {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();
        final RecordingLifeCycle item = new RecordingLifeCycle("item1", events);
        container.addItem(item);

        container.removeItem(item);

        Assertions.assertTrue(events.isEmpty());
        Assertions.assertFalse(container.getItems().contains(item));
        Assertions.assertTrue(item.isStopped());
    }

    @Test
    public void addItem_sameInstanceTwice_throwIllegalArgumentException() {
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();
        final RecordingLifeCycle item = new RecordingLifeCycle("item1", new ArrayList<>());
        container.addItem(item);

        Assertions.assertThrows(IllegalArgumentException.class, () -> container.addItem(item));
    }

    @Test
    public void getItems_returnUnmodifiableCollection() {
        final DefaultLifeCycleContainer<RecordingLifeCycle> container = new DefaultLifeCycleContainer<>();
        final RecordingLifeCycle item = new RecordingLifeCycle("item1", new ArrayList<>());
        container.addItem(item);

        final Collection<RecordingLifeCycle> items = container.getItems();

        Assertions.assertThrows(UnsupportedOperationException.class, () -> items.remove(item));
    }

    /**
     * Контейнер обязан поддерживать реентраный {@code addItem} в момент старта
     * (переход STARTING). Элемент, добавленный из {@code onStart} другого элемента,
     * запускается немедленно — иначе он молча оставался незапущенным: обход живого
     * {@code itemSet} давал {@code ConcurrentModificationException} или терял элемент,
     * добавленного на последнем шаге.
     */
    @Test
    public void addItem_startingContainer_itemStartedImmediately() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<HookedLifeCycle> container = new DefaultLifeCycleContainer<>();
        final HookedLifeCycle item3 = new HookedLifeCycle("item3", events, null, null);
        final HookedLifeCycle item1 = new HookedLifeCycle("item1", events, () -> container.addItem(item3), null);
        final HookedLifeCycle item2 = new HookedLifeCycle("item2", events, null, null);

        container.addItem(item1);
        container.addItem(item2);

        container.start();

        Assertions.assertTrue(item1.isStarted());
        Assertions.assertTrue(item2.isStarted());
        Assertions.assertTrue(item3.isStarted());
        Assertions.assertTrue(container.getItems().contains(item3));
        Assertions.assertTrue(container.isStarted());

        container.stop();

        Assertions.assertTrue(item1.isStopped());
        Assertions.assertTrue(item2.isStopped());
        Assertions.assertTrue(item3.isStopped());
        Assertions.assertTrue(container.isStopped());
    }

    /**
     * Вариант «молча незапущенный элемент»: {@code addItem} из {@code onStart}
     * последнего элемента — нового {@code next()} у итератора не было, исключения не было,
     * контейнер становился STARTED с не запущенным элементом внутри.
     * Ожидается: добавленный элемент реально запущен к завершению {@code start()}.
     */
    @Test
    public void addItem_startingContainerFromLastItem_itemStarted() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<HookedLifeCycle> container = new DefaultLifeCycleContainer<>();
        final HookedLifeCycle item3 = new HookedLifeCycle("item3", events, null, null);
        final HookedLifeCycle item1 = new HookedLifeCycle("item1", events, null, null);
        final HookedLifeCycle item2 = new HookedLifeCycle("item2", events, () -> container.addItem(item3), null);

        container.addItem(item1);
        container.addItem(item2);

        container.start();

        Assertions.assertEquals(Arrays.asList("start:item1", "start:item2", "start:item3"), events);
        Assertions.assertTrue(item3.isStarted());
        Assertions.assertTrue(container.getItems().contains(item3));
        Assertions.assertTrue(container.isStarted());
    }

    /**
     * Контейнер обязан поддерживать реентраный {@code removeItem} в момент старта.
     * Удаление ещё не запущенного элемента из {@code onStart} другого элемента: элемент
     * не должен ни запуститься, ни остаться в контейнере; обход не должен падать
     * ({@code ConcurrentModificationException}) и не должен запустить удалённый элемент
     * «по снимку».
     */
    @Test
    public void removeItem_startingContainer_itemNotStartedAndRemoved() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<HookedLifeCycle> container = new DefaultLifeCycleContainer<>();
        final HookedLifeCycle item2 = new HookedLifeCycle("item2", events, null, null);
        final HookedLifeCycle item1 = new HookedLifeCycle("item1", events, () -> container.removeItem(item2), null);

        container.addItem(item1);
        container.addItem(item2);

        container.start();

        Assertions.assertEquals(Arrays.asList("start:item1"), events);
        Assertions.assertTrue(item1.isStarted());
        Assertions.assertFalse(item2.isStarted());
        Assertions.assertFalse(container.getItems().contains(item2));
        Assertions.assertTrue(container.isStarted());

        container.stop();

        Assertions.assertEquals(Arrays.asList("start:item1", "stop:item1"), events);
        Assertions.assertTrue(container.isStopped());
    }

    /**
     * Контейнер обязан поддерживать реентраный {@code removeItem} в момент остановки
     * (переход STOPPING). Удаление ещё не остановленного элемента из {@code onStop}
     * другого элемента останавливает его вне очереди — немедленно, а текущий обход
     * остановки пропускает уже остановленный элемент. Итог: каждый элемент остановлен
     * ровно один раз, удалённый элемент не остаётся в контейнере.
     */
    @Test
    public void removeItem_stoppingContainer_itemStoppedOutOfTurnAndRemoved() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<HookedLifeCycle> container = new DefaultLifeCycleContainer<>();
        final HookedLifeCycle item1 = new HookedLifeCycle("item1", events, null, null);
        final HookedLifeCycle item2 = new HookedLifeCycle("item2", events, null, null);
        final HookedLifeCycle item3 = new HookedLifeCycle("item3", events, null, () -> container.removeItem(item1));

        container.addItem(item1);
        container.addItem(item2);
        container.addItem(item3);

        container.start();
        container.stop();

        Assertions.assertEquals(Arrays.asList(
                "start:item1", "start:item2", "start:item3",
                "stop:item3", "stop:item1", "stop:item2"
        ), events);
        Assertions.assertTrue(item1.isStopped());
        Assertions.assertTrue(item2.isStopped());
        Assertions.assertTrue(item3.isStopped());
        Assertions.assertFalse(container.getItems().contains(item1));
        Assertions.assertEquals(2, container.getItems().size());
        Assertions.assertTrue(container.isStopped());
    }

    /**
     * Контейнер обязан поддерживать реентраный {@code addItem} в момент остановки
     * (переход STOPPING). Такой элемент регистрируется в контейнере, но не запускается
     * во время уходящей остановки — он запускается при следующем {@code start()}.
     */
    @Test
    public void addItem_stoppingContainer_itemRegisteredAndStartedOnNextStart() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<HookedLifeCycle> container = new DefaultLifeCycleContainer<>();
        final HookedLifeCycle extra = new HookedLifeCycle("extra", events, null, null);
        final HookedLifeCycle item1 = new HookedLifeCycle("item1", events, null, () -> container.addItem(extra));

        container.addItem(item1);

        container.start();
        container.stop();

        Assertions.assertEquals(Arrays.asList("start:item1", "stop:item1"), events);
        Assertions.assertFalse(extra.isStarted());
        Assertions.assertTrue(container.getItems().contains(extra));
        Assertions.assertTrue(container.isStopped());

        container.start();

        Assertions.assertEquals(Arrays.asList(
                "start:item1", "stop:item1", "start:item1", "start:extra"
        ), events);
        Assertions.assertTrue(item1.isStarted());
        Assertions.assertTrue(extra.isStarted());
    }

    /**
     * Учёт запущенных элементов обязан строиться по идентичности, а не по
     * {@code equals}/{@code hashCode} компонента. Компонент легально мутирует своё
     * состояние (и вместе с ним {@code hashCode}) в {@code onStart} — типичный элемент,
     * ведущий счётчик обработанного. Ожидается: {@code stop()} контейнера останавливает
     * такой элемент. Сегодня {@code startedItemSet.remove(item)} промахивается по новому
     * бакету: {@code onStop} не вызывается никогда, а контейнер рапортует {@code STOPPED}
     * с работающим элементом внутри.
     */
    @Test
    public void stop_itemHashCodeDriftedAfterAdd_itemStopped() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<DriftLifeCycle> container = new DefaultLifeCycleContainer<>();
        final DriftLifeCycle item = new DriftLifeCycle("drift", events);
        final int hashBeforeAdd = item.hashCode();

        container.addItem(item);
        container.start();

        Assertions.assertNotEquals(hashBeforeAdd, item.hashCode(), "предусловие: hashCode реально сдвинулся после addItem");

        container.stop();

        Assertions.assertEquals(Arrays.asList("start:drift", "stop:drift"), events);
        Assertions.assertTrue(item.isStopped());
        Assertions.assertTrue(container.isStopped());
    }

    /**
     * Второй фасет: {@code removeItem} обязан вынуть элемент с уехавшим
     * {@code hashCode} — и остановить его, если он запущен. Сегодня {@code itemSet.remove(item)}
     * тоже промахивается: элемент физически остаётся в {@code getItems()} (проверка
     * итератором — {@code contains()} с уехавшим хешем врёт) и никогда не останавливается.
     */
    @Test
    public void removeItem_itemHashCodeDriftedAfterAdd_itemStoppedAndRemoved() throws Exception {
        final List<String> events = new ArrayList<>();
        final DefaultLifeCycleContainer<DriftLifeCycle> container = new DefaultLifeCycleContainer<>();
        final DriftLifeCycle item = new DriftLifeCycle("drift", events);

        container.addItem(item);
        container.start();

        container.removeItem(item);

        Assertions.assertEquals(Arrays.asList("start:drift", "stop:drift"), events);
        Assertions.assertTrue(item.isStopped());
        Assertions.assertFalse(container.getItems().iterator().hasNext(), "элемент обязан покинуть itemSet");
    }

    /**
     * Элемент, сдвигающий {@code hashCode} после регистрации: {@code processed} меняется
     * в {@code onStart}/{@code onStop}. {@code equals} — идентичность, поэтому сам компонент
     * контракт {@code equals}/{@code hashCode} не нарушает; нарушается допущение контейнера
     * о стабильности хеша в bookkeeping-множествах.
     */
    private static final class DriftLifeCycle extends AbstractLifeCycle {

        private final String name;
        private final List<String> events;
        private int processed;

        private DriftLifeCycle(String name, List<String> events) {
            this.name = name;
            this.events = events;
        }

        @Override
        protected void onStart() {
            events.add("start:" + name);
            processed++;
        }

        @Override
        protected void onStop() {
            events.add("stop:" + name);
            processed++;
        }

        @Override
        public boolean equals(Object obj) {
            return this == obj;
        }

        @Override
        public int hashCode() {
            return name.hashCode() * 31 + processed;
        }

        @Override
        public boolean isStarted() {
            return super.isStarted();
        }

        @Override
        public boolean isStopped() {
            return super.isStopped();
        }
    }

    /**
     * Элемент с жизненным циклом, выполняющий дополнительный action в {@code onStart}/{@code onStop}
     * после регистрации собственного события. Используется для реентраных вызовов
     * {@code addItem}/{@code removeItem} из хуков во время перехода контейнера.
     */
    private static final class HookedLifeCycle extends AbstractLifeCycle {

        private final String name;
        private final List<String> events;
        private final Runnable onStartAction;
        private final Runnable onStopAction;

        private HookedLifeCycle(String name, List<String> events, Runnable onStartAction, Runnable onStopAction) {
            this.name = name;
            this.events = events;
            this.onStartAction = onStartAction;
            this.onStopAction = onStopAction;
        }

        @Override
        protected void onStart() {
            events.add("start:" + name);
            if (onStartAction != null) {
                onStartAction.run();
            }
        }

        @Override
        protected void onStop() {
            events.add("stop:" + name);
            if (onStopAction != null) {
                onStopAction.run();
            }
        }

        @Override
        public boolean isStarted() {
            return super.isStarted();
        }

        @Override
        public boolean isStopped() {
            return super.isStopped();
        }
    }

    private static final class RecordingLifeCycle extends AbstractLifeCycle {

        private final String name;
        private final List<String> events;

        private RecordingLifeCycle(String name, List<String> events) {
            this.name = name;
            this.events = events;
        }

        @Override
        protected void onStart() {
            events.add("start:" + name);
        }

        @Override
        protected void onStop() {
            events.add("stop:" + name);
        }

        @Override
        public boolean isStarted() {
            return super.isStarted();
        }

        @Override
        public boolean isStarting() {
            return super.isStarting();
        }

        @Override
        public boolean isStopped() {
            return super.isStopped();
        }

        @Override
        public boolean isStopping() {
            return super.isStopping();
        }

        @Override
        public boolean isFailed() {
            return super.isFailed();
        }
    }

}
