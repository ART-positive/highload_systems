package ru.itmo.courses.enrollment.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import ru.itmo.courses.course.model.Course;

import java.time.Instant;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Enrollment {
    private Long id;

    @NotNull @Positive private Long studentId;

    @NotNull private Course course;

    @NotNull @Setter private EnrollmentStatus status;

    @Min(0)
    @Max(100)
    @Setter
    private Integer grade;

    @NotNull private Instant enrolledAt;

    public Enrollment(
            Long studentId,
            Course course,
            EnrollmentStatus status,
            Integer grade,
            Instant enrolledAt) {
        this.studentId = studentId;
        this.course = course;
        this.status = status;
        this.grade = grade;
        this.enrolledAt = enrolledAt;
    }

    public void reactivate(Instant enrolledAt) {
        this.status = EnrollmentStatus.ENROLLED;
        this.grade = null;
        this.enrolledAt = enrolledAt;
    }
}
