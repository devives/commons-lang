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

import java.io.Serializable;
import java.util.Objects;
import java.util.function.Function;

/**
 * Однопоточная реализация хранителя состояний объекта.
 *
 * @param <STATE> Тип экземпляров состояний.
 */
public final class StateHolderImpl<STATE> extends StateHolderBase<STATE> implements StateHolder<STATE>, Serializable {
    private static final long serialVersionUID = 1L;
    /**
     * Текущее состояние.
     */
    private STATE state_;

    /**
     * Создаёт хранитель состояния.
     *
     * @param initialState начальное состояние.
     * @throws NullPointerException если {@code initialState} равен {@code null}.
     */
    public StateHolderImpl(STATE initialState) {
        state_ = Objects.requireNonNull(initialState, "initialState");
    }

    protected STATE internalGet() {
        return state_;
    }

    protected void internalSet(STATE state) {
        state_ = Objects.requireNonNull(state, "state");
    }

    @SafeVarargs
    @Override
    public final boolean isExpected(STATE... expected) {
        return super.isExpected(expected);
    }

    @Override
    public boolean trySet(STATE expected, STATE value) {
        return super.trySet(expected, value);
    }

    @Override
    public boolean trySet(STATE[] expected, STATE value) {
        return super.trySet(expected, value);
    }

    @Override
    public void set(STATE value) {
        super.set(value);
    }

    @SafeVarargs
    @Override
    public final void validate(STATE... expected) {
        super.validate(expected);
    }

    @Override
    public <E extends InvalidStateException> void validate(STATE expected, Function<STATE, E> exceptionSupplier) throws E {
        super.validate(expected, exceptionSupplier);
    }

    @Override
    public <E extends InvalidStateException> void validate(STATE[] expected, Function<STATE, E> exceptionSupplier) throws E {
        super.validate(expected, exceptionSupplier);
    }
}
