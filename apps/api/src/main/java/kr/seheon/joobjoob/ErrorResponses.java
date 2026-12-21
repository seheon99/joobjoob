package kr.seheon.joobjoob;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.http.HttpStatus;

/**
 * The error statuses a {@code /v1} handler can answer with, including those thrown by the services it calls. The
 * contract publishes each one as an {@code application/problem+json} response. Two are added without being listed:
 * 400 for any operation that takes a body or parameters, and a body-less 401 for every bearer operation. Don't list
 * 401 here.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ErrorResponses {

	HttpStatus[] value();

}
