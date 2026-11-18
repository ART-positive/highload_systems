package ru.itmo.courses.course.model;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import ru.itmo.courses.enrollment.model.Enrollment;
import ru.itmo.courses.program.model.StudyProgram;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Course {
    private Long id;

    @NotNull @Positive @Setter private Long professorId;

    @NotBlank
    @Size(max = 200)
    @Setter
    private String title;

    @NotNull
    @Size(max = 4000)
    @Setter
    private String description;

    @Positive @Setter private int capacity;

    @NotNull @Setter private LocalDate startDate;

    @NotNull @Setter private LocalDate endDate;

    @NotNull @Setter private CourseStatus status;

    private Set<StudyProgram> programs = new HashSet<>();

    @Getter(AccessLevel.NONE)
    private Set<Enrollment> enrollments = new HashSet<>();

    public Course(
            Long professorId,
            String title,
            String description,
            int capacity,
            LocalDate startDate,
            LocalDate endDate,
            CourseStatus status) {
        this.professorId = professorId;
        this.title = title;
        this.description = description;
        this.capacity = capacity;
        this.startDate = startDate;
        this.endDate = endDate;
        this.status = status;
    }

    @AssertTrue(message = "Дата окончания не может быть раньше даты начала")
    public boolean isDateRangeValid() {
        return startDate == null || endDate == null || !endDate.isBefore(startDate);
    }
}
