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

import java.util.*;

/**
 * Не синхронизированная реализация контейнера элементов с жизненным циклом.
 * <p>
 * Учёт элементов (проверка дубликата при добавлении, гейт остановки) ведётся по
 * идентичности экземпляра: {@code equals}/{@code hashCode} самого компонента в нём не
 * участвуют и могут быть любыми, в том числе нестабильными. Порядок регистрации и
 * запуска — порядок {@link #addItem}, остановка — в обратном порядке.
 *
 * @param <T> тип элементов контейнера.
 */
public final class DefaultLifeCycleContainer<T extends LifeCycle> extends AbstractLifeCycle implements LifeCycleContainer<T> {
    private static final long serialVersionUID = 1L;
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
    public DefaultLifeCycleContainer() {
    }

    /**
     * Добавляет элемент в контейнер.
     * <p>
     * Запущенный или стартующий контейнер (переход {@code STARTING}) запускает элемент
     * немедленно — реентраный вызов из {@code onStart} другого элемента не должен терять
     * элемент незапущенным. Остановленный, останавливающийся или отказавший контейнер
     * только регистрирует элемент: он будет запущен при следующем {@link #start()}.
     * <p>
     * Если элемент отверг запуск (в том числе потому, что уже запущен или находится в
     * переходном состоянии), он удаляется из контейнера, а исключение пробрасывается вызывавшему.
     * <p>
     * Дубликатом считается тот же экземпляр; {@code equals}/{@code hashCode} компонента
     * в проверке не участвуют.
     */
    public void addItem(T lifeCycle) {
        Objects.requireNonNull(lifeCycle, "Item cannot be null");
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

    public void removeItem(T lifeCycle) {
        Objects.requireNonNull(lifeCycle, "Item cannot be null");
        final ItemKey key = new ItemKey(lifeCycle);
        try {
            internalStopItem(key);
        } finally {
            itemSet.remove(key);
        }
    }

    @Override
    public Collection<T> getItems() {
        final List<T> items = new ArrayList<T>(itemSet.size());
        for (ItemKey key : itemSet) {
            items.add(asItem(key));
        }
        return Collections.unmodifiableList(items);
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
