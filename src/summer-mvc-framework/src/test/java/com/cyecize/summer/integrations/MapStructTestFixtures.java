package com.cyecize.summer.integrations;

import com.cyecize.summer.common.annotations.Service;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

public class MapStructTestFixtures {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PersonEntity {
        private String firstName;
        private String lastName;
        private int age;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PersonDto {
        private String fullName;
        private int age;
    }

    @Service
    public static class NameFormattingHelper {
        @Named("formatFull")
        public String formatName(PersonEntity entity) {
            final String first = entity.getFirstName() != null ? entity.getFirstName().trim().toUpperCase() : "";
            return first + " " + entity.getLastName();
        }
    }

    @Mapper(componentModel = "jakarta", uses = NameFormattingHelper.class, injectionStrategy = InjectionStrategy.CONSTRUCTOR)
    public interface PersonMapper {
        @Mapping(target = "fullName", source = ".", qualifiedByName = "formatFull")
        PersonDto toDto(PersonEntity entity);
    }

    /**
     * Also tests default component model (no jakarta.inject annotations on generated Impl).
     */
    @Mapper
    public interface SimplePersonMapper {
        @Mapping(target = "fullName", source = "firstName")
        PersonDto toSimpleDto(PersonEntity entity);
    }
}
