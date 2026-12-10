package dev.gupia.ide.project;

import java.util.Objects;

public final class Dependency {
    public final String group;
    public final String artifact;
    public final String version;

    public Dependency(String group, String artifact, String version) {
        this.group = group;
        this.artifact = artifact;
        this.version = version;
    }

    public String coordinate() {
        return group + ":" + artifact + ":" + version;
    }

    public String path() {
        return group.replace('.', '/') + "/" + artifact + "/" + version + "/"
                + artifact + "-" + version;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Dependency)) {
            return false;
        }
        Dependency that = (Dependency) o;
        return group.equals(that.group) && artifact.equals(that.artifact)
                && version.equals(that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(group, artifact, version);
    }

    @Override
    public String toString() {
        return coordinate();
    }
}
