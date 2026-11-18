package ru.itmo.courses.program.repository;

import ru.itmo.courses.common.application.PageQuery;
import ru.itmo.courses.common.application.PageResult;
import ru.itmo.courses.program.model.*;

import java.util.Optional;

public interface ProgramRepository {
    Optional<StudyProgram> findById(Long id);

    <S extends StudyProgram> S save(S entity);

    void delete(StudyProgram entity);

    boolean existsById(Long id);

    Optional<StudyProgram> findLockedById(long id);

    PageResult<StudyProgram> findAll(PageQuery pageable);

    PageResult<StudyProgram> findByCoursesId(long courseId, PageQuery pageable);
}
