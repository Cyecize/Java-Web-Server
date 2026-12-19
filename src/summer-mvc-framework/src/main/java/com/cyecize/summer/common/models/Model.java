package com.cyecize.summer.common.models;

import com.cyecize.http.HttpSession;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.constants.RoutingConstants;
import org.jtwig.JtwigModel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Component(lifespan = ServiceLifeSpan.REQUEST)
public class Model extends JtwigModel {

    private final Map<String, Object> attributesMap = new LinkedHashMap<>();

    public Model() {
        super();
    }

    @Autowired
    @SuppressWarnings("unchecked")
    public Model(HttpSession session) {
        final Map<String, Object> attributes = session != null
                ? (Map<String, Object>) session.getAttribute(RoutingConstants.REDIRECT_ATTRIBUTES_SESSION_ID)
                : null;
        if (attributes != null && !attributes.isEmpty()) {
            this.populateModel(new LinkedHashMap<>(attributes));
            session.addAttribute(RoutingConstants.REDIRECT_ATTRIBUTES_SESSION_ID, null);
        }
    }

    public void addAttribute(String name, Object value) {
        this.attributesMap.put(name, value);
        super.with(name, value);
    }

    public boolean hasAttribute(String name) {
        return this.attributesMap.containsKey(name) || super.get(name).isPresent();
    }

    public Object getAttribute(String name) {
        if (this.attributesMap.containsKey(name)) {
            return this.attributesMap.get(name);
        }
        if (super.get(name).isPresent()) {
            return super.get(name).get().getValue();
        }
        return null;
    }

    /**
     * Exposes all attributes added to this model as a read-only map so pluggable
     * {@code TemplateRenderingService} implementations (Thymeleaf, Freemarker, Pebble, etc.)
     * can render views without depending on JTwig internals.
     */
    public Map<String, Object> getAttributes() {
        return Collections.unmodifiableMap(this.attributesMap);
    }

    private void populateModel(Map<String, Object> attributes) {
        attributes.forEach(this::addAttribute);
    }
}
