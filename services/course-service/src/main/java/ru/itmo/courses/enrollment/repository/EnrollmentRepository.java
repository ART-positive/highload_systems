package ru.itmo.courses.enrollment.repository;

import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.common.application.PageResult;
import ru.itmo.courses.enrollment.model.*;

import java.util.Optional;

public interface EnrollmentRepository {
    Optional<Enrollment> findById(Long id);

    <S extends Enrollment> S save(S entity);

    void delete(Enrollment entity);

    boolean existsById(Long id);

    Optional<Enrollment> findByStudentIdAndCourseId(long studentId, long courseId);

    Optional<Long> findCourseIdById(long id);

    long countByCourseIdAndStatus(long courseId, EnrollmentStatus status);

    boolean existsByCourseIdAndStatusAndGradeIsNull(long courseId, EnrollmentStatus status);

    PageResult<Enrollment> search(
            Long studentId, Long courseId, EnrollmentStatus status, PageQuery pageable);

    int changeStatus(long courseId, EnrollmentStatus source, EnrollmentStatus target);

    java.util.List<Long> findStudentIdsByCourseIdAndStatus(long courseId, EnrollmentStatus status);
}
