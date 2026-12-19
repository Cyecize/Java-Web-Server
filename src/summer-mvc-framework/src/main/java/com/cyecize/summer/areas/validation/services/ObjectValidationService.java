package com.cyecize.summer.areas.validation.services;

import com.cyecize.summer.areas.validation.interfaces.BindingResult;

import java.lang.reflect.Parameter;

public interface ObjectValidationService {

    void validateBindingModel(Object bindingModel, BindingResult bindingResult);

    default void validateParameter(Parameter parameter, Object value, BindingResult bindingResult) {
    }
}
