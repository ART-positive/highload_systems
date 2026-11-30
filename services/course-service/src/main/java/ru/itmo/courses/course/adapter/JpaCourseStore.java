package ru.itmo.courses.course.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;

import ru.itmo.courses.common.application.*;
import ru.itmo.courses.course.model.*;
import ru.itmo.courses.course.repository.CourseRepository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaCourseStore implements CourseRepository {
    private final CourseJpaRepository jpa;

    private Pageable request(PageQuery p) {
        return PageRequest.of(p.page(), p.size(), Sort.by("id"));
    }

    private <T> PageResult<T> page(Page<T> p) {
        return new PageResult<>(p.getContent(), p.getTotalElements(), p.hasNext());
    }

    public Optional<Course> findById(Long id) {
        return jpa.findById(id);
    }

    public <S extends Course> S save(S entity) {
        return jpa.save(entity);
    }

    public void delete(Course entity) {
        jpa.delete(entity);
    }

    public boolean existsById(Long id) {
        return jpa.existsById(id);
    }

    public Optional<Course> findLockedById(long id) {
        return jpa.findLockedById(id);
    }

    public PageResult<Course> search(CourseStatus status, Long programId, PageQuery query) {
        return page(jpa.search(status, programId, request(query)));
    }

    public PageResult<Course> scroll(
            long afterId, CourseStatus status, Long programId, PageQuery query) {
        var slice = jpa.scroll(afterId, status, programId, request(query));
        return new PageResult<>(slice.getContent(), 0, slice.hasNext());
    }

    public boolean existsByProgramsId(long programId) {
        return jpa.existsByProgramsId(programId);
    }
}
