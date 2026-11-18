package ru.itmo.courses.course.repository;

import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.common.application.PageResult;
import ru.itmo.courses.course.model.*;

import java.util.Optional;

public interface CourseRepository {
    Optional<Course> findById(Long id);

    <S extends Course> S save(S entity);

    void delete(Course entity);

    boolean existsById(Long id);

    Optional<Course> findLockedById(long id);

    PageResult<Course> search(CourseStatus status, Long programId, PageQuery pageable);

    PageResult<Course> scroll(
            long afterId, CourseStatus status, Long programId, PageQuery pageable);

    boolean existsByProgramsId(long programId);
}
