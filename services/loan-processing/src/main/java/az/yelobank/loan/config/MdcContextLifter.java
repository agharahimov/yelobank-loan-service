package az.yelobank.loan.config;

import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.reactivestreams.Subscription;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Operators;
import reactor.util.context.Context;

@Component
public class MdcContextLifter {

    private static final String HOOK_KEY = "mdcContextLifter";

    @PostConstruct
    public void registerHook() {
        Hooks.onEachOperator(HOOK_KEY, Operators.lift((scannable, subscriber) -> new MdcLifter<>(subscriber)));
    }

    @PreDestroy
    public void cleanupHook() {
        Hooks.resetOnEachOperator(HOOK_KEY);
    }

    private static final class MdcLifter<T> implements CoreSubscriber<T> {

        private final CoreSubscriber<? super T> delegate;

        private MdcLifter(CoreSubscriber<? super T> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void onSubscribe(Subscription subscription) {
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(T value) {
            copyToMdc();
            delegate.onNext(value);
        }

        @Override
        public void onError(Throwable throwable) {
            copyToMdc();
            delegate.onError(throwable);
        }

        @Override
        public void onComplete() {
            copyToMdc();
            delegate.onComplete();
        }

        @Override
        public Context currentContext() {
            return delegate.currentContext();
        }

        private void copyToMdc() {
            Context context = currentContext();
            if (context.hasKey(CorrelationIdFilter.CORRELATION_ID_KEY)) {
                MDC.put(CorrelationIdFilter.CORRELATION_ID_KEY, context.get(CorrelationIdFilter.CORRELATION_ID_KEY));
            } else {
                MDC.remove(CorrelationIdFilter.CORRELATION_ID_KEY);
            }
        }
    }
}
