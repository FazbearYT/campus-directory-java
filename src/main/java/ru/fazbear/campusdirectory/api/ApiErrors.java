package ru.fazbear.campusdirectory.api;

import java.io.IOException;
import java.util.NoSuchElementException;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ru.fazbear.campusdirectory.io.FutureVersionException;
import ru.fazbear.campusdirectory.service.ReadOnlyContactException;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler
    ProblemDetail invalidArchive(IOException error) {
        if (NestedExceptionUtils.getMostSpecificCause(error) instanceof FutureVersionException future) {
            ProblemDetail problem = invalidData(future);
            problem.setProperty("code", "VERSION_TOO_NEW");
            return problem;
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Не удалось прочитать архив контактов");
    }

    @ExceptionHandler
    ProblemDetail invalidData(IllegalArgumentException error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
    }

    @ExceptionHandler
    ProblemDetail notFound(NoSuchElementException error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
    }

    @ExceptionHandler
    ProblemDetail conflict(ContactConflictException error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, error.getMessage());
    }

    @ExceptionHandler
    ProblemDetail readOnly(ReadOnlyContactException error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, error.getMessage());
    }
}
