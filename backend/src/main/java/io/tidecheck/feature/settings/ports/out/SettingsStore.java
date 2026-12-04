package io.tidecheck.feature.settings.ports.out;

import io.tidecheck.domain.AppSetting;
import java.util.List;
import java.util.Optional;

/** Outbound port: the settings application layer never touches Panache directly. */
public interface SettingsStore {

    List<AppSetting> listAll();

    Optional<AppSetting> findByKey(String key);

    void save(AppSetting setting);

    void deleteByKey(String key);
}
