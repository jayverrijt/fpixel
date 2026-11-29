using System.Reflection;
using System.Runtime.Loader;

namespace FPixel.Modifiers.Host;

/// <summary>
/// Isolated, collectible AssemblyLoadContext per modifier instance so modifiers
/// can be loaded, unloaded, and updated per world without restarting the server/client.
/// </summary>
public sealed class ModifierLoadContext : AssemblyLoadContext
{
    private readonly AssemblyDependencyResolver _resolver;

    public ModifierLoadContext(string pluginPath) : base(isCollectible: true)
    {
        _resolver = new AssemblyDependencyResolver(pluginPath);
    }

    protected override Assembly? Load(AssemblyName assemblyName)
    {
        // Share the SDK assembly with the host so IFPixelModifier and event types match
        if (assemblyName.Name == "FPixel.Modifiers.SDK")
        {
            return typeof(FPixel.Modifiers.SDK.IFPixelModifier).Assembly;
        }

        string? assemblyPath = _resolver.ResolveAssemblyToPath(assemblyName);
        if (assemblyPath != null)
        {
            return LoadFromAssemblyPath(assemblyPath);
        }

        return null;
    }

    protected override IntPtr LoadUnmanagedDll(string unmanagedDllName)
    {
        string? libraryPath = _resolver.ResolveUnmanagedDllToPath(unmanagedDllName);
        if (libraryPath != null)
        {
            return LoadUnmanagedDllFromPath(libraryPath);
        }

        return IntPtr.Zero;
    }
}
