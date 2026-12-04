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
package com.devives.commons.lang;

import com.devives.commons.lang.exception.AggregateException;
import com.devives.commons.lang.exception.ArgumentNullException;
import com.devives.commons.lang.function.FailableFunction;
import com.devives.commons.lang.function.FailableProcedure;
import com.devives.commons.lang.function.ThrowableProcedure;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/**
 * The class contains helper methods for working with exception objects.
 */
public final class ExceptionUtils {

    private ExceptionUtils() {
    }

    /**
     * Returns the error message text along with the stack.
     *
     * @param throwable exception.
     * @return a string containing the message and stack.
     */
    public static String getMessageWithStackTrace(Throwable throwable) {
        return getStackTrace_(throwable, true);
    }

    /**
     * Returns a string representation of the exception stack.
     * @param throwable exception.
     * @return a string containing the stack.
     */
    public static String getStackTrace(Throwable throwable) {
        return getStackTrace_(throwable, false);
    }

    private static String getStackTrace_(Throwable throwable, boolean printMessage) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream printStream = new PrintStream(out);
        if (throwable != null) {
            if (printMessage && StringUtils.nonEmpty(throwable.getMessage())) {
                printStream.println(throwable.getMessage());
            }
            throwable.printStackTrace(printStream);
        } else {
            new ArgumentNullException("throwable").printStackTrace(printStream);
        }
        printStream.flush();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Returns the original exception.
     *
     * @param throwable exception
     * @return the original exception.
     */
    public static Throwable getInitialCause(final Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /**
     * The method checks for the presence of specified classes in the exception chain
     *
     * @param throwable    The exception chain to be checked
     * @param innerClasses Classes of the exceptions to be searched for
     * @return {@code true} if the exception chain contains exceptions of the specified classes, otherwise {@code false}.
     */
    @SafeVarargs
    public static boolean hasCauseOfClass(Throwable throwable, Class<? extends Throwable>... innerClasses) {
        Throwable t = throwable;
        while (t != null) {
            for (Class<?> clazz : innerClasses) {
                if (t.getClass() == clazz) {
                    return true;
                }
            }
            t = t.getCause();
        }
        return false;
    }

    /**
     * The method suppresses exceptions of the specified types and throws the rest.
     *
     * @param func            anonymous method.
     * @param failResult      result in case of exception suppression.
     * @param suppressClasses types of suppressed exceptions.
     * @param <R>       result type of the anonymous method.
     * @param <E>       type of suppressed exceptions.
     * @return result of the anonymous method or <code>failResult</code> if an exception was suppressed.
     */
    @SafeVarargs
    static public <R, E extends Throwable> R suppressExceptionOfClass(FailableFunction<R> func, R failResult, Class<E>... suppressClasses) {
        try {
            return func.apply();
        } catch (Throwable th) {
            for (Class<?> exClass : suppressClasses) {
                if (exClass.isInstance(th)) {
                    return failResult;
                }
            }
            throw asUnchecked(th);
        }
    }

    /**
     * The method suppresses exceptions of the specified types and throws the rest.
     *
     * @param proc      anonymous method.
     * @param suppressClasses types of suppressed exceptions.
     * @param <E>       type of suppressed exceptions.
     */
    @SafeVarargs
    static public <E extends Throwable> void suppressExceptionOfClass(FailableProcedure proc, Class<E>... suppressClasses) {
        try {
            proc.accept();
        } catch (Throwable th) {
            for (Class<?> exClass : suppressClasses) {
                if (exClass.isInstance(th)) {
                    return;
                }
            }
            throw asUnchecked(th);
        }
    }

    static private final String DEFAULT_AGGREGATE_EXCEPTION_MESSAGE = "The group of Exceptions was thrown";

    /**
     * Throws an exception if the collection of exceptions is not empty.
     * If there is one exception in the collection, it will be thrown.
     * If there are several exceptions in the collection, the first collected exception will be thrown
     * with the rest added to its Throwable.getSuppressed() collection (in iteration order; occurrences of the
     * first exception itself are skipped to avoid self-suppression).<br>
     * Example usage: collection of exceptions thrown while processing a collection of some objects.
     * <pre>{@code
     * List<Exception> collector = new ArrayList<>();
     * for (AutoCloseable item : iterable) {
     *      try {
     *          item.close();
     *      } catch (Exception e) {
     *          collector.add(e);
     *      }
     * }
     * ExceptionUtils.throwCollected(collector);
     * }</pre>
     *
     * @param collection Collection of exceptions
     * @param <E>        type of exceptions.
     */
    static public <E extends Throwable> void throwCollected(Collection<E> collection) /*throws E*/ {
        if (!collection.isEmpty()) {
            final Iterator<E> iterator = collection.iterator();
            final E first = iterator.next();
            while (iterator.hasNext()) {
                addSuppressedUnlessSelf(first, iterator.next());
            }
            throw ExceptionUtils.asUnchecked(first);
        }
    }

    /**
     * Adds {@code secondary} to the {@link Throwable#getSuppressed()} collection of {@code primary},
     * skipping the attach when both refer to the same exception instance: a throwable cannot suppress
     * itself and {@link Throwable#addSuppressed(Throwable)} throws
     * {@link IllegalArgumentException}('Self-suppression not permitted') on identity. Use it wherever
     * an instance that may be shared with the receiver (for example, the cause of a wrapper exception)
     * is attached as suppressed.
     *
     * @param primary   the exception that receives the suppressed one.
     * @param secondary the exception to attach; the call is a no-op when it is the same instance.
     */
    static public void addSuppressedUnlessSelf(Throwable primary, Throwable secondary) {
        if (primary != secondary) {
            primary.addSuppressed(secondary);
        }
    }

    /**
     * Throws an exception if the collection of exceptions is not empty.
     * The thrown {@link AggregateException} carries {@code message} (a default message is used when it is null or empty)
     * and contains all the collected exceptions in its Throwable.getSuppressed() collection (in iteration order).
     * Unlike {@link #throwCollected(Collection)}, a collected exception is never thrown as the primary one:
     * even a single collected exception is wrapped.<br>
     * Example usage: collection of exceptions thrown while processing a collection of some objects.
     * <pre>{@code
     * List<Exception> collector = new ArrayList<>();
     * for (AutoCloseable item : iterable) {
     *      try {
     *          item.close();
     *      } catch (Exception e) {
     *          collector.add(e);
     *      }
     * }
     * ExceptionUtils.throwCollected(collector, "Exceptions was thrown while close collection of objects");
     * }</pre>
     *
     * @param collection Collection of exceptions
     * @param message    Message of the aggregate exception; a default message is used when it is null or empty.
     * @param <E>        type of exceptions.
     */
    static public <E extends Throwable> void throwCollected(Collection<E> collection, String message) /*throws E*/ {
        if (!collection.isEmpty()) {
            throw new AggregateException(
                    StringUtils.getFirstNonEmpty(message, DEFAULT_AGGREGATE_EXCEPTION_MESSAGE),
                    collection);
        }
    }

    /**
     * Throws an exception created by {@code factory} if the collection of exceptions is not empty.
     * The factory is invoked lazily (only when the collection is not empty); the exception it returns receives
     * all the collected exceptions in its Throwable.getSuppressed() collection (in iteration order) and is thrown
     * as is, checked exceptions included (see {@link #asUnchecked(Throwable)}).
     * Unlike {@link #throwCollected(Collection)}, a collected exception is never thrown as the primary one:
     * even a single collected exception is wrapped.<br>
     * Note: {@code factory} is checked for non-nullness before the collection is inspected, so a null factory
     * fails even for an empty collection. The exception returned by the factory must not be an element of
     * {@code collection} — an exception cannot be added to itself as suppressed.
     *
     * @param collection Collection of exceptions
     * @param factory    Supplier of the exception to throw; must not be {@code null} and must return a
     *                   non-{@code null} exception.
     * @param <E>        type of exceptions.
     */
    static public <E extends Throwable> void throwCollected(Collection<E> collection, Supplier<Throwable> factory) /*throws E*/ {
        Objects.requireNonNull(factory, "The factory is required.");
        if (!collection.isEmpty()) {
            Throwable throwable = Objects.requireNonNull(factory.get(), "The factory must return an instance of Throwable.");
            collection.forEach(throwable::addSuppressed);
            throw ExceptionUtils.asUnchecked(throwable);
        }
    }

    /**
     * PRETENDS to return an exception wrapped or cast to an unchecked exception.
     * IN FACT throws {@code throwable} without checking the compiler for handling checked exceptions.
     * Used as a hack to reduce code clutter caused by incorrectly used checked exceptions.
     * <p>
     * Unlike throwAsUnchecked, allows using constructs like
     * {@code throws ExceptionUtils.asUnchecked(e)} to explain to the compiler that after this method
     * nothing will be executed anymore.
     *
     * @param throwable type castable throwable.
     * @param <E>       type of exceptions.
     * @return exception instance.
     */
    public static <E extends RuntimeException> E asUnchecked(final Throwable throwable) {
        // claim that the typeErasure invocation throws a RuntimeException
        return ExceptionUtils.<E, RuntimeException>eraseType(throwable);
    }

    /**
     * Claims a Throwable is another Throwable type using type erasure. This
     * hides a checked exception from the Java compiler, allowing a checked
     * exception to be thrown without having the exception in the method's throw
     * clause.
     */
    @SuppressWarnings("unchecked")
    private static <R, T extends Throwable> R eraseType(final Throwable throwable) throws T {
        throw (T) throwable;
    }

    /**
     * Converts checked exceptions thrown by the method into unchecked ones.
     * A service method to reduce code in lambda expressions when calling methods with checked exceptions.
     * <pre>{@code
     *   List<File> tempFiles = uploadItems.stream().map(item -> ExceptionUtils.asUnchecked(item::getFile)).collect(Collectors.toList());
     * }</pre>
     *
     * @param func anonymous method.
     * @param <R>  result type of the anonymous method.
     * @return result of the anonymous method.
     */
    static public <R> R passChecked(FailableFunction<R> func) {
        try {
            return func.apply();
        } catch (Exception e) {
            throw asUnchecked(e);
        }
    }

    /**
     * Converts checked exceptions thrown by the method into unchecked ones.
     * A service method to reduce code in lambda expressions when calling methods with checked exceptions.
     * <pre>{@code
     *   List<File> tempFiles = uploadItems.stream().map(item -> ExceptionUtils.asUnchecked(item::getFile)).collect(Collectors.toList());
     * }</pre>
     *
     * @param proc anonymous method.
     */
    static public void passChecked(FailableProcedure proc) {
        try {
            proc.accept();
        } catch (Exception e) {
            throw asUnchecked(e);
        }
    }

    /**
     * The method processes exceptions thrown from each anonymous method in the <code>procs</code> collection, forming
     * a collection of exceptions.
     * <pre>{@code
     *   ExceptionUtils.collect(obj1::someProc, obj2::someProc).ifPresent(ExceptionUtils::throwCollected);
     * }</pre>
     *
     * @param procs array of anonymous methods.
     * @return collection of occurred exceptions.
     */
    @SafeVarargs
    static public Optional<List<Throwable>> collect(ThrowableProcedure<? extends Throwable>... procs) {
        List<Throwable> throwables = null;
        for (ThrowableProcedure<? extends Throwable> proc : procs) {
            try {
                proc.accept();
            } catch (Throwable thr) {
                if (throwables == null) {
                    throwables = new ArrayList<>();
                }
                throwables.add(thr);
            }
        }
        return Optional.ofNullable(throwables);
    }

    /**
     * The method processes exceptions thrown from each anonymous method in the <code>procs</code> collection, forming
     * a collection of exceptions. If one exception was thrown during the execution of anonymous methods, it will be thrown
     * from the current method. If several exceptions were thrown, the first one will be thrown from the method
     * with the rest added to its {@link Throwable#getSuppressed()} collection.
     *
     * @param procs array of anonymous methods.
     */
    @SafeVarargs
    static public void collectAndThrow(ThrowableProcedure<? extends Throwable>... procs) {
        collect(procs).ifPresent(ExceptionUtils::throwCollected);
    }

    /**
     * Method restore {@link Thread#isInterrupted()} flag if {@code throwable instanceof InterruptedException}.
     *
     * @param throwable Throwable
     */
    static public void restoreInterruptIfIsInterruptedException(Throwable throwable) {
        Objects.requireNonNull(throwable);
        if (throwable instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Проверяет, достижимо ли исключение {@code target} через {@code throwable} по цепочкам cause и suppressed.
     * Сравнение выполняется по ссылке; циклические ссылки в графе исключений допускаются.
     *
     * @param target    искомое исключение.
     * @param throwable исключение, с которого начинается обход.
     * @return {@code true}, если {@code target} совпадает с {@code throwable} или достижимо из него.
     */
    static public boolean isEqualOrReferenced(Throwable target, Throwable throwable) {
        if (throwable == null || target == null) {
            return false;
        }
        if (throwable == target) {
            return true;
        }
        if (throwable.getCause() == target) {
            return true;
        }
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> stack = new ArrayDeque<>();
        stack.push(throwable);
        while (!stack.isEmpty()) {
            Throwable t = stack.pop();
            if (t == target) {
                return true;
            }
            if (!visited.add(t)) {
                continue;
            }
            if (t.getCause() != null) {
                stack.push(t.getCause());
            }
            for (Throwable s : t.getSuppressed()) {
                stack.push(s);
            }
        }
        return false;
    }


    private static final String INDENT = "    ";
    private static final String CAUSE_CAPTION = "Caused by: ";
    private static final String SUPPRESSED_CAPTION = "Suppressed: ";
    private static final String CIRCULAR_CAPTION = "[CIRCULAR REFERENCE: ";


    /**
     * Собирает многострочный текст из сообщений всего дерева исключения, включая подавленные
     * ({@link Throwable#getSuppressed()}), без стек-трейсов.
     * <p>
     * Каждое исключение представлено в виде {@link Throwable#toString()} (имя класса и сообщение) на отдельной строке.
     * Вложенные исключения выводятся с отступом на уровень глубже владельца: подавленные — с префиксом
     * {@value #SUPPRESSED_CAPTION}, причина — с префиксом {@value #CAUSE_CAPTION}. Циклические ссылки помечаются
     * и обрываются.
     * <p>
     * Пример:
     * <pre>
     * Exception: exception
     *     Suppressed: S: s
     *         Caused by: T: t
     *     Caused by: B: b
     * </pre>
     *
     * @param throwable исключение
     * @return многострочный текст с сообщениями дерева исключений
     */
    public static String getMessageTree(Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        sb.append(Objects.requireNonNull(throwable, "throwable"));
        appendNested(sb, throwable, 1, Collections.newSetFromMap(new IdentityHashMap<>()));
        return sb.toString();
    }

    private static void appendNested(StringBuilder sb, Throwable throwable, int depth, Set<Throwable> visited) {
        visited.add(throwable);
        for (Throwable suppressed : throwable.getSuppressed()) {
            appendEnclosed(sb, suppressed, SUPPRESSED_CAPTION, depth, visited);
        }
        Throwable cause = throwable.getCause();
        if (cause != null) {
            appendEnclosed(sb, cause, CAUSE_CAPTION, depth, visited);
        }
    }

    private static void appendEnclosed(StringBuilder sb, Throwable throwable, String caption, int depth,
                                       Set<Throwable> visited) {
        sb.append(System.lineSeparator());
        for (int i = 0; i < depth; i++) {
            sb.append(INDENT);
        }
        sb.append(caption);
        if (visited.contains(throwable)) {
            sb.append(CIRCULAR_CAPTION).append(throwable).append(']');
            return;
        }
        sb.append(throwable);
        appendNested(sb, throwable, depth + 1, visited);
    }

}
