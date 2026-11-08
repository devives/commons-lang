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
package com.devives.commons.state;

import com.devives.commons.lang.CloseableBase;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.NotSerializableException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.function.Function;

/**
 * Сериализуемость иерархии {@code Stateful} → {@code CloseableBase} не должна зависеть
 * от подставленной реализации {@link StateHolder}: контракт интерфейса допускает
 * сторонние реализации, а {@link Serializable} входит в его наследование — значит
 * round-trip обязан проходить и со штатным {@link StateHolderImpl}, и со сторонним
 * хранителем.
 * <p>
 * Тесты выросли из красных проверок ревью {@code state}-пакета: до включения
 * {@code Serializable} в контракт {@link StateHolder} сериализация {@code Stateful}
 * со сторонним хранителем падала с {@link NotSerializableException}. Включённый
 * контракт сделал их зелёными — теперь это регрессионная страховка того контракта:
 * его деградация снова покрасит эти тесты.
 */
public class StatefulSerializationTest {

    /**
     * Сериализация {@link Stateful} со сторонней реализацией {@link StateHolder}
     * проходит и восстанавливает состояние.
     */
    @Test
    public void stateful_mustSerializeWithAnyAdmissibleHolder() throws Exception {
        final PlainStateful restored = roundTrip(new PlainStateful(new PlainHolder<>("A")));
        Assertions.assertEquals("A", restored.state());
    }

    /**
     * То же для {@code CloseableBase}-наследника: closeable/lifecycle-объекты
     * сериализуются наравне с прямыми потомками {@link Stateful}.
     */
    @Test
    public void closeableBase_mustSerializeWithAnyAdmissibleHolder() throws Exception {
        roundTrip(new PlainCloseable(new PlainHolder<>(StateFactory.named("OPENED"))));
    }

    /**
     * Со штатным {@link StateHolderImpl} сериализация проходит и восстанавливает
     * состояние — базовый случай, на котором проверяется сам round-trip.
     */
    @Test
    public void stateful_withStandardHolder_serializesAndRestoresState() throws Exception {
        final PlainStateful restored = roundTrip(new PlainStateful(new StateHolderImpl<>("A")));
        Assertions.assertEquals("A", restored.state());
    }

    @SuppressWarnings("unchecked")
    private static <T> T roundTrip(Object value) throws Exception {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (T) in.readObject();
        }
    }

    /**
     * Сторонняя реализация {@link StateHolder}: ровно та, которую допускает контракт
     * интерфейса. {@code Serializable} она получает по наследованию от интерфейса, а
     * не явным объявлением — в этом смысл теста.
     */
    private static final class PlainHolder<T> implements StateHolder<T> {
        private static final long serialVersionUID = 1L;
        private T state_;

        PlainHolder(T initialState) {
            state_ = initialState;
        }

        @Override
        public T get() {
            return state_;
        }

        @Override
        public void set(T value) {
            state_ = value;
        }

        @Override
        public boolean trySet(T expected, T value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean trySet(T[] expected, T value) {
            throw new UnsupportedOperationException();
        }

        @SafeVarargs
        @Override
        public final boolean isExpected(T... expected) {
            throw new UnsupportedOperationException();
        }

        @SafeVarargs
        @Override
        public final void validate(T... expected) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <E extends InvalidStateException> void validate(T expected, Function<T, E> exceptionSupplier) throws E {
            throw new UnsupportedOperationException();
        }

        @Override
        public <E extends InvalidStateException> void validate(T[] expected, Function<T, E> exceptionSupplier) throws E {
            throw new UnsupportedOperationException();
        }
    }

    private static final class PlainStateful extends Stateful<String> {
        PlainStateful(StateHolder<String> stateHolder) {
            super(stateHolder);
        }

        String state() {
            return getStateHolder().get();
        }
    }

    private static final class PlainCloseable extends CloseableBase {
        PlainCloseable(StateHolder<State> stateHolder) {
            super(stateHolder);
        }

        @Override
        protected void onClose() {
        }
    }
}
