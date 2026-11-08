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
import com.devives.commons.lang.Mutex;
import com.devives.commons.lang.call.Try;
import com.devives.commons.lang.ref.Ref;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Синхронизированная реализация контейнера элементов с жизненным циклом.
 * <p>
 * Поведение идентично {@link DefaultLifeCycleContainer}; отличие — в синхронизации:
 * все открытые методы выполняются под монитором контейнера, поэтому реентраные вызовы
 * {@link #addItem}/{@link #removeItem} из {@code onStart}/{@code onStop} поддерживаются
 * (монитор реентранен), а конкурентный вызов из другого потока во время перехода
 * дожидается его завершения. Переходы {@link #start()}/{@link #stop()} дополнительно
 * выполняются под монитором хранителя состояния ({@code performAtomicWork}); порядок
 * фиксации этих двух блокировок в контейнере однонаправлен: сначала монитор контейнера,
 * затем монитор хранителя.
 * <p>
 * Учёт элементов (проверка дубликата при добавлении, гейт остановки) ведётся по
 * идентичности экземпляра: {@code equals}/{@code hashCode} самого компонента в нём не
 * участвуют и могут быть любыми, в том числе нестабильными. Порядок регистрации и
 * запуска — порядок {@link #addItem}, остановка — в обратном порядке.
 *
 * @param <T> тип элементов контейнера.
 */
public final class SynchronizedLifeCycleContainer<T extends LifeCycle> extends AbstractSynchronizedLifeCycle implements LifeCycleContainer<T> {
    private static final long serialVersionUID = 1L;
    /**
     * Мьютекс контейнера: под ним выполняются все открытые методы и переходы.
     * Сериализуем, как и требует сериализуемость контейнера.
     */
    private final Mutex mutex_ = new Mutex();
    /**
     * Содержит ключи управляемых элементов в порядке регистрации.
     */
    private final LinkedHashSet<ItemKey> itemSet = new LinkedHashSet<ItemKey>();
    /**
     * Содержит ключи запущенных элементов.
     */
    private final LinkedHashSet<ItemKey> startedItemSet = new LinkedHashSet<ItemKey>();

    /**
     * Создаёт пустой контейнер в состоянии {@link LifeCycleStates#STOPPED}.
     */
    public SynchronizedLifeCycleContainer() {
    }

    /**
     * Запускает контейнер и все содержащиеся в нём элементы.
     * <p>
     * Выполняется под монитором контейнера.
     */
    @Override
    public void start() throws Exception {
        synchronized (mutex_) {
            super.start();
        }
    }

    /**
     * Останавливает все содержащиеся в контейнере элементы и контейнер.
     * <p>
     * Выполняется под монитором контейнера.
     */
    @Override
    public void stop() throws Exception {
        synchronized (mutex_) {
            super.stop();
        }
    }

    /**
     * Добавляет элемент в контейнер.
     * <p>
     * Запущенный или стартующий контейнер (переход {@code STARTING}) запускает элемент
     * немедленно — реентраный вызов из {@code onStart} другого элемента не должен терять
     * элемент незапущенным. Остановленный, останавливающийся или отказавший контейнер
     * только регистрирует элемент: он будет запущен при следующем {@link #start()}.
     * Конкурентный вызов из другого потока во время перехода дожидается его завершения
     * и применяется уже к состоянию после перехода.
     * <p>
     * Если элемент отверг запуск (в том числе потому, что уже запущен или находится в
     * переходном состоянии), он удаляется из контейнера, а исключение пробрасывается вызывавшему.
     * <p>
     * Дубликатом считается тот же экземпляр; {@code equals}/{@code hashCode} компонента
     * в проверке не участвуют.
     */
    @Override
    public void addItem(T lifeCycle) {
        Objects.requireNonNull(lifeCycle, "Item cannot be null");
        synchronized (mutex_) {
            final ItemKey key = new ItemKey(lifeCycle);
            if (!itemSet.add(key)) {
                throw new IllegalArgumentException("A duplicate element in a container.");
            }
            if (isStarted() || isStarting()) {
                Try.runnable(() -> {
                    internalStartItem(key);
                }).onCatch((th) -> {
                    itemSet.remove(key);
                    throw th;
                }).run();
            }
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Выполняется под монитором контейнера; конкурентный вызов во время перехода
     * дожидается его завершения, после чего элемент (если он ещё не остановлен обходом
     * остановки) бывает остановлен и удалён.
     */
    @Override
    public void removeItem(T lifeCycle) {
        Objects.requireNonNull(lifeCycle, "Item cannot be null");
        synchronized (mutex_) {
            final ItemKey key = new ItemKey(lifeCycle);
            try {
                internalStopItem(key);
            } finally {
                itemSet.remove(key);
            }
        }
    }

    @Override
    public Collection<T> getItems() {
        synchronized (mutex_) {
            final List<T> items = new ArrayList<T>(itemSet.size());
            for (ItemKey key : itemSet) {
                items.add(asItem(key));
            }
            return Collections.unmodifiableList(items);
        }
    }

    /**
     * Ключ элемента — identity-ключ: {@code equals}/{@code hashCode} построены на ссылке на
     * экземпляр и не зависят от {@code equals}/{@code hashCode}, которые задал сам компонент
     * (они могут быть и нестабильными). {@link System#identityHashCode} не меняется
     * за всё время жизни экземпляра. {@link LinkedHashSet} по таким ключам сохраняет порядок
     * регистрации.
     */
    private static final class ItemKey {

        private final LifeCycle item;

        private ItemKey(LifeCycle item) {
            this.item = item;
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof ItemKey && ((ItemKey) obj).item == item;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(item);
        }
    }

    @SuppressWarnings("unchecked")
    private T asItem(ItemKey key) {
        return (T) key.item;
    }

    private void internalStartItem(ItemKey key) {
        if (startedItemSet.add(key)) {
            try {
                key.item.start();
            } catch (Throwable th) {
                startedItemSet.remove(key);
                throw ExceptionUtils.asUnchecked(th);
            }
        }
    }

    private void internalStopItem(ItemKey key) {
        if (startedItemSet.remove(key)) {
            try {
                key.item.stop();
            } catch (Exception e) {
                throw ExceptionUtils.asUnchecked(e);
            }
        }
    }

    private void internalStopItems() {
        final List<Throwable> collector = new ArrayList<>();
        final ItemKey[] array = itemSet.toArray(new ItemKey[0]);
        for (int i = array.length - 1; i >= 0; i--) {
            try {
                internalStopItem(array[i]);
            } catch (Throwable e) {
                collector.add(e);
            }
        }
        ExceptionUtils.throwCollected(collector);
    }

    private void internalStartItems() {
        // При исключении на старте любого элемента, исключение будет передано в {@link #onFailure).
        // Обход идёт по снимку: реентраные addItem/removeItem из onStart элементов не должны
        // ломать обход живого множества. Удалённые во время перехода элементы
        // пропускаются; добавленные запускаются немедленно в addItem и в снимок не входят.
        for (ItemKey key : new ArrayList<>(itemSet)) {
            if (itemSet.contains(key)) {
                internalStartItem(key);
            }
        }
    }

    @Override
    protected void onStart() throws Exception {
        internalStartItems();
    }

    @Override
    protected void onStop() throws Exception {
        internalStopItems();
    }

    @Override
    protected FailureAction onFailure(Ref<Throwable> thRef) {
        try {
            internalStopItems();
        } catch (Throwable th1) {
            thRef.get().addSuppressed(th1);
        }
        return super.onFailure(thRef);
    }

    @Override
    public void addListener(Listener listener) {
        super.addListener(listener);
    }

    @Override
    public void removeListener(Listener listener) {
        super.removeListener(listener);
    }

}
