package uz.obo.platform.common.web;

import java.util.List;

/** A response holding a complete, unpaged list. */
public record ItemsResponse<T>(List<T> items) {}
