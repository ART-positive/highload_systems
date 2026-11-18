package ru.itmo.courses.events.adapter;

import org.springframework.stereotype.Component;

import ru.itmo.courses.events.domain.IntegrationEvent;

import tools.jackson.databind.json.JsonMapper;

@Component
public class EventJson {
    private final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();

    public String encode(IntegrationEvent event) {
        return mapper.writeValueAsString(event);
    }

    public IntegrationEvent decode(String json) {
        return mapper.readValue(json, IntegrationEvent.class);
    }
}
