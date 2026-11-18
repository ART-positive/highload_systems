package ru.itmo.courses.common.config;

import static ru.itmo.courses.common.security.UseCaseTransactions.wrap;

import org.springframework.context.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;

import ru.itmo.courses.common.application.Actor;
import ru.itmo.courses.course.application.UserDirectoryPort;
import ru.itmo.courses.course.repository.CourseRepository;
import ru.itmo.courses.course.service.CourseService;
import ru.itmo.courses.enrollment.repository.EnrollmentRepository;
import ru.itmo.courses.enrollment.service.EnrollmentService;
import ru.itmo.courses.events.application.EventOutbox;
import ru.itmo.courses.program.repository.ProgramRepository;
import ru.itmo.courses.program.service.ProgramService;

import java.time.Clock;

@Configuration
public class UseCaseConfiguration {
    @Bean
    CourseService courseService(
            CourseRepository courses,
            UserDirectoryPort users,
            ProgramRepository programs,
            EnrollmentRepository enrollments,
            Actor actor,
            Clock clock,
            EventOutbox events,
            PlatformTransactionManager tx) {
        return wrap(
                new CourseService(courses, users, programs, enrollments, actor, clock, events),
                tx,
                "create",
                "update",
                "delete",
                "attachProgram",
                "detachProgram",
                "changeStatus");
    }

    @Bean
    EnrollmentService enrollmentService(
            EnrollmentRepository enrollments,
            CourseRepository courses,
            UserDirectoryPort users,
            Actor actor,
            Clock clock,
            EventOutbox events,
            PlatformTransactionManager tx) {
        return wrap(
                new EnrollmentService(enrollments, courses, users, actor, clock, events),
                tx,
                "enroll",
                "grade",
                "drop");
    }

    @Bean
    ProgramService programService(
            ProgramRepository programs, CourseRepository courses, PlatformTransactionManager tx) {
        return wrap(new ProgramService(programs, courses), tx, "create", "update", "delete");
    }
}
