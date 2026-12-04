package io.tidecheck.feature.settings.adapters.out;

import io.tidecheck.domain.AppSetting;
import io.tidecheck.feature.settings.ports.out.SettingsStore;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;

/** Driven adapter over the Panache active-record entity. */
@ApplicationScoped
public class PanacheSettingsStore implements SettingsStore {

    @Override
    public List<AppSetting> listAll() {
        return AppSetting.listAll();
    }

    @Override
    public Optional<AppSetting> findByKey(String key) {
        return Optional.ofNullable(AppSetting.findById(key));
    }

    @Override
    public void save(AppSetting setting) {
        if (!setting.isPersistent()) {
            setting.persist();
        }
    }

    @Override
    public void deleteByKey(String key) {
        AppSetting.deleteById(key);
    }
}
