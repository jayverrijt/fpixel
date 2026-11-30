package net.fpixel.modifiers;

import java.util.ArrayList;
import java.util.List;

public class ModifierInfo {
    private String id;
    private String name;
    private String version = "1.0.0";
    private String author = "Community";
    private String description = "";
    private String entryAssembly = "";
    private String entryType = "";
    private boolean bedrockCompatible = true;
    private boolean javaCompatible = true;
    private List<String> categories = new ArrayList<>();
    private String packageFile = "";

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name != null && !name.isBlank() ? name : id; }
    public void setName(String name) { this.name = name; }

    public String getVersion() { return version != null ? version : "1.0.0"; }
    public void setVersion(String version) { this.version = version; }

    public String getAuthor() { return author != null ? author : "Community"; }
    public void setAuthor(String author) { this.author = author; }

    public String getDescription() { return description != null ? description : ""; }
    public void setDescription(String description) { this.description = description; }

    public String getEntryAssembly() { return entryAssembly; }
    public void setEntryAssembly(String entryAssembly) { this.entryAssembly = entryAssembly; }

    public String getEntryType() { return entryType; }
    public void setEntryType(String entryType) { this.entryType = entryType; }

    public boolean isBedrockCompatible() { return bedrockCompatible; }
    public void setBedrockCompatible(boolean bedrockCompatible) { this.bedrockCompatible = bedrockCompatible; }

    public boolean isJavaCompatible() { return javaCompatible; }
    public void setJavaCompatible(boolean javaCompatible) { this.javaCompatible = javaCompatible; }

    public List<String> getCategories() { return categories != null ? categories : List.of(); }
    public void setCategories(List<String> categories) { this.categories = categories; }

    public String getPackageFile() { return packageFile; }
    public void setPackageFile(String packageFile) { this.packageFile = packageFile; }
}
