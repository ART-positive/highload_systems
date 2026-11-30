package ru.itmo.courses.program.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Repository;

import ru.itmo.courses.common.application.*;
import ru.itmo.courses.program.model.*;
import ru.itmo.courses.program.repository.ProgramRepository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class JpaProgramStore implements ProgramRepository {
    private final ProgramJpaRepository jpa;

    private Pageable request(PageQuery p) {
        return PageRequest.of(p.page(), p.size(), Sort.by("id"));
    }

    private <T> PageResult<T> page(Page<T> p) {
        return new PageResult<>(p.getContent(), p.getTotalElements(), p.hasNext());
    }

    public Optional<StudyProgram> findById(Long id) {
        return jpa.findById(id);
    }

    public <S extends StudyProgram> S save(S entity) {
        return jpa.save(entity);
    }

    public void delete(StudyProgram entity) {
        jpa.delete(entity);
    }

    public boolean existsById(Long id) {
        return jpa.existsById(id);
    }

    public Optional<StudyProgram> findLockedById(long id) {
        return jpa.findLockedById(id);
    }

    public PageResult<StudyProgram> findAll(PageQuery query) {
        return page(jpa.findAll(request(query)));
    }

    public PageResult<StudyProgram> findByCoursesId(long id, PageQuery query) {
        return page(jpa.findByCoursesId(id, request(query)));
    }
}
