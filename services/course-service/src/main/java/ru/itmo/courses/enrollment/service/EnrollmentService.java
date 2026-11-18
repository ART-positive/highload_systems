package ru.itmo.courses.enrollment.service;

import lombok.RequiredArgsConstructor;

import ru.itmo.courses.common.application.Actor;
import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.common.application.PageResult;
import ru.itmo.courses.common.exception.ConflictException;
import ru.itmo.courses.common.exception.ForbiddenException;
import ru.itmo.courses.common.exception.NotFoundException;
import ru.itmo.courses.course.application.UserDirectoryPort;
import ru.itmo.courses.course.model.Course;
import ru.itmo.courses.course.model.CourseStatus;
import ru.itmo.courses.course.repository.CourseRepository;
import ru.itmo.courses.enrollment.dto.EnrollmentRequest;
import ru.itmo.courses.enrollment.dto.EnrollmentResponse;
import ru.itmo.courses.enrollment.model.Enrollment;
import ru.itmo.courses.enrollment.model.EnrollmentStatus;
import ru.itmo.courses.enrollment.repository.EnrollmentRepository;
import ru.itmo.courses.user.model.UserRole;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

@RequiredArgsConstructor
public class EnrollmentService {
    private final EnrollmentRepository enrollments;
    private final CourseRepository courses;
    private final UserDirectoryPort users;
    private final Actor actor;
    private final Clock clock;
    private final ru.itmo.courses.events.application.EventOutbox events;

    public PageResult<EnrollmentResponse> list(
            Long studentId, Long courseId, EnrollmentStatus status, int page, int size) {
        if (actor.hasRole("STUDENT")) {
            if (studentId != null) actor.owner(studentId);
            studentId = actor.id();
        } else if (actor.hasRole("PROFESSOR")) {
            if (courseId == null) throw new ForbiddenException("Укажите свой courseId");
            var course =
                    courses.findById(courseId)
                            .orElseThrow(() -> new NotFoundException("Курс не найден"));
            actor.owner(course.getProfessorId());
        }
        return enrollments
                .search(studentId, courseId, status, PageQuery.page(page, size))
                .map(this::toResponse);
    }

    public EnrollmentResponse get(long id) {
        Enrollment enrollment = find(id);
        actor.owner(
                actor.hasRole("PROFESSOR")
                        ? enrollment.getCourse().getProfessorId()
                        : enrollment.getStudentId());
        return toResponse(enrollment);
    }

    /** Блокировка курса перед проверкой мест защищает от одновременного зачисления сверх лимита. */
    public Registration enroll(EnrollmentRequest request) {
        actor.owner(request.studentId());
        Course course =
                courses.findLockedById(request.courseId())
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "Курс " + request.courseId() + " не найден"));
        if (course.getStatus() != CourseStatus.ENROLLMENT_OPEN
                || !LocalDate.now(clock).isBefore(course.getStartDate())) {
            throw new ConflictException(
                    "Запись доступна только при открытом наборе до даты начала курса");
        }
        long studentId = users.requireActive(request.studentId(), UserRole.STUDENT).id();
        Enrollment existing =
                enrollments.findByStudentIdAndCourseId(studentId, course.getId()).orElse(null);
        if (existing != null && existing.getStatus() != EnrollmentStatus.DROPPED) {
            throw new ConflictException("Студент уже записан на этот курс");
        }
        if (enrollments.countByCourseIdAndStatus(course.getId(), EnrollmentStatus.ENROLLED)
                >= course.getCapacity()) {
            throw new ConflictException("На курсе нет свободных мест");
        }
        if (existing != null) {
            existing.reactivate(Instant.now(clock));
            notifyStudent(existing, "ENROLLED", "Вы записаны на курс");
            return new Registration(toResponse(existing), false);
        }
        Enrollment saved =
                enrollments.save(
                        new Enrollment(
                                studentId,
                                course,
                                EnrollmentStatus.ENROLLED,
                                null,
                                Instant.now(clock)));
        notifyStudent(saved, "ENROLLED", "Вы записаны на курс");
        return new Registration(toResponse(saved), true);
    }

    public EnrollmentResponse grade(long id, int grade) {
        Enrollment enrollment = lockedEnrollment(id);
        actor.owner(enrollment.getCourse().getProfessorId());
        if (enrollment.getCourse().getStatus() != CourseStatus.IN_PROGRESS
                || enrollment.getStatus() != EnrollmentStatus.ENROLLED) {
            throw new ConflictException("Оценка выставляется участнику только во время обучения");
        }
        if (grade < 0 || grade > 100) {
            throw new IllegalArgumentException("Оценка должна быть от 0 до 100");
        }
        enrollment.setGrade(grade);
        notifyStudent(enrollment, "GRADE_ASSIGNED", "Ваша оценка: " + grade);
        return toResponse(enrollment);
    }

    /** Логический отказ сохраняет историю; повторный вызов не меняет результат. */
    public void drop(long id) {
        Enrollment enrollment = lockedEnrollment(id);
        actor.owner(enrollment.getStudentId());
        if (enrollment.getStatus() == EnrollmentStatus.DROPPED) {
            return;
        }
        Course course = enrollment.getCourse();
        if (enrollment.getStatus() != EnrollmentStatus.ENROLLED
                || (course.getStatus() != CourseStatus.ENROLLMENT_OPEN
                        && course.getStatus() != CourseStatus.ENROLLMENT_CLOSED)
                || !LocalDate.now(clock).isBefore(course.getStartDate())) {
            throw new ConflictException("Отказ от курса невозможен только до начала обучения");
        }
        enrollment.setStatus(EnrollmentStatus.DROPPED);
        notifyStudent(enrollment, "ENROLLMENT_DROPPED", "Вы отказались от курса");
    }

    private void notifyStudent(Enrollment enrollment, String type, String message) {
        events.append(
                "course-events",
                ru.itmo.courses.events.domain.IntegrationEvent.create(
                        type,
                        enrollment.getStudentId(),
                        null,
                        message + ": " + enrollment.getCourse().getTitle()));
    }

    private Enrollment lockedEnrollment(long id) {
        // До блокировки читаем только ID курса, чтобы не загрузить устаревшую запись студента.
        long courseId = enrollments.findCourseIdById(id).orElseThrow(() -> missing(id));
        courses.findLockedById(courseId).orElseThrow(() -> new NotFoundException("Курс не найден"));
        return find(id);
    }

    private Enrollment find(long id) {
        return enrollments.findById(id).orElseThrow(() -> missing(id));
    }

    private NotFoundException missing(long id) {
        return new NotFoundException("Запись на курс " + id + " не найдена");
    }

    private EnrollmentResponse toResponse(Enrollment enrollment) {
        return new EnrollmentResponse(
                enrollment.getId(),
                enrollment.getStudentId(),
                enrollment.getCourse().getId(),
                enrollment.getStatus(),
                enrollment.getGrade(),
                enrollment.getEnrolledAt());
    }

    public record Registration(EnrollmentResponse enrollment, boolean created) {}
}
