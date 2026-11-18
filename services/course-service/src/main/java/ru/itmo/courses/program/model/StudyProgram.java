package ru.itmo.courses.program.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import ru.itmo.courses.course.model.Course;

import java.util.HashSet;
import java.util.Set;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StudyProgram {
    private Long id;

    @NotBlank
    @Pattern(regexp = "[A-Z0-9_-]+")
    @Size(max = 40)
    @Setter
    private String code;

    @NotBlank
    @Size(max = 200)
    @Setter
    private String name;

    @NotNull
    @Size(max = 4000)
    @Setter
    private String description;

    @Setter private boolean archived;

    @Getter(AccessLevel.NONE)
    private Set<Course> courses = new HashSet<>();

    public StudyProgram(String code, String name, String description, boolean archived) {
        this.code = code;
        this.name = name;
        this.description = description;
        this.archived = archived;
    }
}
