package ru.itmo.courses.enrollment.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;

import ru.itmo.courses.common.application.*;
import ru.itmo.courses.enrollment.model.*;
import ru.itmo.courses.enrollment.repository.EnrollmentRepository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaEnrollmentStore implements EnrollmentRepository {
    private final EnrollmentJpaRepository jpa;

    private Pageable request(PageQuery p) {
        return PageRequest.of(p.page(), p.size(), Sort.by("id"));
    }

    private <T> PageResult<T> page(Page<T> p) {
        return new PageResult<>(p.getContent(), p.getTotalElements(), p.hasNext());
    }

    public Optional<Enrollment> findById(Long id) {
        return jpa.findById(id);
    }

    public <S extends Enrollment> S save(S entity) {
        return jpa.save(entity);
    }

    public void delete(Enrollment entity) {
        jpa.delete(entity);
    }

    public boolean existsById(Long id) {
        return jpa.existsById(id);
    }

    public Optional<Enrollment> findByStudentIdAndCourseId(long studentId, long courseId) {
        return jpa.findByStudentIdAndCourseId(studentId, courseId);
    }

    public Optional<Long> findCourseIdById(long id) {
        return jpa.findCourseIdById(id);
    }

    public long countByCourseIdAndStatus(long id, EnrollmentStatus status) {
        return jpa.countByCourseIdAndStatus(id, status);
    }

    public boolean existsByCourseIdAndStatusAndGradeIsNull(long id, EnrollmentStatus status) {
        return jpa.existsByCourseIdAndStatusAndGradeIsNull(id, status);
    }

    public PageResult<Enrollment> search(
            Long studentId, Long courseId, EnrollmentStatus status, PageQuery query) {
        return page(jpa.search(studentId, courseId, status, request(query)));
    }

    public int changeStatus(long id, EnrollmentStatus source, EnrollmentStatus target) {
        return jpa.changeStatus(id, source, target);
    }

    public java.util.List<Long> findStudentIdsByCourseIdAndStatus(
            long id, EnrollmentStatus status) {
        return jpa.findStudentIdsByCourseIdAndStatus(id, status);
    }
}
