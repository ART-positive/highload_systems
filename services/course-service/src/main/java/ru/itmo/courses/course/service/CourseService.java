package ru.itmo.courses.course.service;

import lombok.RequiredArgsConstructor;

import ru.itmo.courses.common.api.CursorResponse;
import ru.itmo.courses.common.application.Actor;
import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.common.application.PageResult;
import ru.itmo.courses.common.exception.ConflictException;
import ru.itmo.courses.common.exception.NotFoundException;
import ru.itmo.courses.course.application.UserDirectoryPort;
import ru.itmo.courses.course.dto.CourseRequest;
import ru.itmo.courses.course.dto.CourseResponse;
import ru.itmo.courses.course.model.Course;
import ru.itmo.courses.course.model.CourseStatus;
import ru.itmo.courses.course.repository.CourseRepository;
import ru.itmo.courses.enrollment.model.EnrollmentStatus;
import ru.itmo.courses.enrollment.repository.EnrollmentRepository;
import ru.itmo.courses.program.model.StudyProgram;
import ru.itmo.courses.program.repository.ProgramRepository;
import ru.itmo.courses.user.dto.UserResponse;
import ru.itmo.courses.user.model.UserRole;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@RequiredArgsConstructor
public class CourseService {
    private final CourseRepository courses;
    private final UserDirectoryPort users;
    private final ProgramRepository programs;
    private final EnrollmentRepository enrollments;
    private final Actor actor;
    private final Clock clock;
    private final ru.itmo.courses.events.application.EventOutbox events;

    public PageResult<CourseResponse> list(
            CourseStatus status, Long programId, int page, int size) {
        return courses.search(status, programId, PageQuery.page(page, size)).map(this::toResponse);
    }

    public CursorResponse<CourseResponse> scroll(
            long afterId, CourseStatus status, Long programId, int size) {
        PageResult<Course> slice =
                courses.scroll(afterId, status, programId, PageQuery.cursor(afterId, size));
        List<CourseResponse> content = slice.getContent().stream().map(this::toResponse).toList();
        Long nextCursor = slice.hasNext() ? content.getLast().id() : null;
        return new CursorResponse<>(content, slice.hasNext(), nextCursor);
    }

    public CourseResponse get(long id) {
        return toResponse(courses.findById(id).orElseThrow(() -> missing(id)));
    }

    public UserResponse getProfessor(long id) {
        Course course = courses.findById(id).orElseThrow(() -> missing(id));
        return users.getUser(course.getProfessorId());
    }

    public CourseResponse create(CourseRequest request) {
        actor.owner(request.professorId());
        requireFutureStart(request.startDate());
        long professorId = activeProfessor(request.professorId());
        return toResponse(
                courses.save(
                        new Course(
                                professorId,
                                request.title().strip(),
                                request.description(),
                                request.capacity(),
                                request.startDate(),
                                request.endDate(),
                                CourseStatus.DRAFT)));
    }

    public CourseResponse update(long id, CourseRequest request) {
        Course course = locked(id);
        requireState(course, CourseStatus.DRAFT);
        actor.owner(request.professorId());
        requireFutureStart(request.startDate());
        course.setProfessorId(activeProfessor(request.professorId()));
        course.setTitle(request.title().strip());
        course.setDescription(request.description());
        course.setCapacity(request.capacity());
        course.setStartDate(request.startDate());
        course.setEndDate(request.endDate());
        return toResponse(course);
    }

    public void delete(long id) {
        Course course = locked(id);
        requireState(course, CourseStatus.DRAFT);
        courses.delete(course);
    }

    public void attachProgram(long courseId, long programId) {
        Course course = locked(courseId);
        StudyProgram program =
                programs.findLockedById(programId)
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "Образовательная программа "
                                                        + programId
                                                        + " не найдена"));
        if (program.isArchived()) {
            throw new ConflictException("Нельзя добавлять курс в архивную программу");
        }
        course.getPrograms().add(program);
    }

    public void detachProgram(long courseId, long programId) {
        Course course = locked(courseId);
        course.getPrograms().removeIf(program -> program.getId().equals(programId));
    }

    /** Изменения курса и записей студентов сначала блокируют одну и ту же строку курса. */
    public CourseResponse changeStatus(long id, CourseStatus target) {
        Course course = locked(id);
        switch (target) {
            case ENROLLMENT_OPEN -> {
                requireState(course, CourseStatus.DRAFT);
                requireFutureStart(course.getStartDate());
                activeProfessor(course.getProfessorId());
            }
            case ENROLLMENT_CLOSED -> requireState(course, CourseStatus.ENROLLMENT_OPEN);
            case IN_PROGRESS -> {
                requireState(course, CourseStatus.ENROLLMENT_CLOSED);
                if (LocalDate.now(clock).isBefore(course.getStartDate())) {
                    throw new ConflictException("Дата начала курса ещё не наступила");
                }
            }
            case COMPLETED -> completeEnrollments(course);
            case CANCELLED -> cancelEnrollments(course);
            case DRAFT -> throw new ConflictException("Возврат курса в черновик не предусмотрен");
        }
        course.setStatus(target);
        return toResponse(course);
    }

    private void completeEnrollments(Course course) {
        requireState(course, CourseStatus.IN_PROGRESS);
        if (enrollments.existsByCourseIdAndStatusAndGradeIsNull(
                course.getId(), EnrollmentStatus.ENROLLED)) {
            throw new ConflictException("Для завершения курса выставьте оценки всем участникам");
        }
        enrollments.changeStatus(
                course.getId(), EnrollmentStatus.ENROLLED, EnrollmentStatus.COMPLETED);
    }

    private void cancelEnrollments(Course course) {
        if (course.getStatus() == CourseStatus.COMPLETED
                || course.getStatus() == CourseStatus.CANCELLED) {
            throw new ConflictException("Завершённый или уже отменённый курс нельзя отменить");
        }
        for (long studentId :
                enrollments.findStudentIdsByCourseIdAndStatus(
                        course.getId(), EnrollmentStatus.ENROLLED)) {
            events.append(
                    "course-events",
                    ru.itmo.courses.events.domain.IntegrationEvent.create(
                            "COURSE_CANCELLED",
                            studentId,
                            null,
                            "Курс отменён: " + course.getTitle()));
        }
        // Статусы записей, курса и outbox сохраняются или откатываются вместе.
        enrollments.changeStatus(
                course.getId(), EnrollmentStatus.ENROLLED, EnrollmentStatus.CANCELLED);
    }

    private Course locked(long id) {
        Course course = courses.findLockedById(id).orElseThrow(() -> missing(id));
        actor.owner(course.getProfessorId());
        return course;
    }

    private long activeProfessor(long id) {
        return users.requireActive(id, UserRole.PROFESSOR).id();
    }

    private void requireFutureStart(LocalDate startDate) {
        if (!startDate.isAfter(LocalDate.now(clock))) {
            throw new ConflictException("Дата начала должна быть позже текущей даты UTC");
        }
    }

    private void requireState(Course course, CourseStatus expected) {
        if (course.getStatus() != expected) {
            throw new ConflictException(
                    "Операция требует состояния " + expected + ", текущее: " + course.getStatus());
        }
    }

    private NotFoundException missing(long id) {
        return new NotFoundException("Курс " + id + " не найден");
    }

    private CourseResponse toResponse(Course course) {
        return new CourseResponse(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getProfessorId(),
                course.getCapacity(),
                course.getStartDate(),
                course.getEndDate(),
                course.getStatus());
    }
}
