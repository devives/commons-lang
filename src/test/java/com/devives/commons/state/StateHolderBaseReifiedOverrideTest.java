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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.function.Function;

/**
 * Регрессия на снятие {@code final} с {@link StateHolderBase#isExpected(Object[])}.
 * <p>
 * Подкласс с реифицированным переопределением {@code isExpected(String...)} получает мостовой метод,
 * кастующий {@code Object[] → String[]}. Если базовая реализация {@code trySet} строит varargs-массив
 * сама ( erased-вызов {@code isExpected(expected)} ), мост бросит {@link ClassCastException} до
 * сравнения. Тесты закрепляют контракт: семантика {@code trySet}/{@code validate} обязана сохраняться
 * и на таком подклассе.
 */
public class StateHolderBaseReifiedOverrideTest {

    /** Подкласс со специализированным (реифицированным) переопределением varargs-проверки. */
    private static class ReifiedHolder extends StateHolderBase<String> {
        private String state_ = "A";

        @Override
        protected String internalGet() {
            return state_;
        }

        @Override
        protected void internalSet(String state) {
            state_ = Objects.requireNonNull(state, "state");
        }

        @Override
        public boolean isExpected(String... expected) {
            return super.isExpected(expected);
        }
    }

    /** Контрольный подкласс без переопределений. */
    private static class PlainHolder extends StateHolderBase<String> {
        private String state_ = "A";

        @Override
        protected String internalGet() {
            return state_;
        }

        @Override
        protected void internalSet(String state) {
            state_ = Objects.requireNonNull(state, "state");
        }
    }

    @Test
    public void trySet_singleExpected_match_setsState() {
        final ReifiedHolder holder = new ReifiedHolder();
        Assertions.assertTrue(holder.trySet("A", "B"), "trySet должен применить совпавшее ожидаемое состояние");
        Assertions.assertEquals("B", holder.get());
    }

    @Test
    public void trySet_singleExpected_mismatch_returnsFalse() {
        final ReifiedHolder holder = new ReifiedHolder();
        Assertions.assertFalse(holder.trySet("X", "B"), "trySet не должен менять состояние при несовпадении");
        Assertions.assertEquals("A", holder.get());
    }

    @Test
    public void trySet_arrayExpected_match_setsState() {
        final ReifiedHolder holder = new ReifiedHolder();
        Assertions.assertTrue(holder.trySet(new String[]{"A", "Z"}, "B"));
        Assertions.assertEquals("B", holder.get());
    }

    @Test
    public void isExpected_reifiedDirectCall_works() {
        final ReifiedHolder holder = new ReifiedHolder();
        Assertions.assertTrue(holder.isExpected("A", "Z"));
        Assertions.assertFalse(holder.isExpected("Z"));
    }

    @Test
    public void validate_varargs_and_supplier_overloads_notBrokenByOverride() {
        final ReifiedHolder holder = new ReifiedHolder();
        holder.validate("A");
        holder.validate("A", "Z");
        holder.validate(new String[]{"A"}, actual -> new InvalidStateException("unexpected state: " + actual));
        Assertions.assertThrows(InvalidStateException.class, () -> holder.validate("X"));
    }

    @Test
    public void trySet_singleExpected_controlPlainHolder_works() {
        final PlainHolder holder = new PlainHolder();
        Assertions.assertTrue(holder.trySet("A", "B"));
        Assertions.assertEquals("B", holder.get());
    }
}
