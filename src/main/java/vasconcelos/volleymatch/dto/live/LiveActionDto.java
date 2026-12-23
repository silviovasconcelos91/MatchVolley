package vasconcelos.volleymatch.dto.live;

import vasconcelos.volleymatch.model.match.ActionCategory;

/**
 * @param key open vocabulary owned by the front; the keys interpreted by the backend are in {@code LiveActionKeys}
 */
public record LiveActionDto(String key, String label, ActionCategory category) {}
