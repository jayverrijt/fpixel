namespace FPixel.Modifiers.SDK;

public interface IFPixelModifier
{
    void OnEnable(IModifierContext context);
    void OnDisable();
    void OnTick(TickEvent e);
    void OnPlayerJoin(PlayerJoinEvent e);
    void OnPlayerQuit(PlayerQuitEvent e);
    void OnBlockBreak(BlockBreakEvent e);
    void OnBlockPlace(BlockPlaceEvent e);
    void OnPlayerInteract(PlayerInteractEvent e);
    void OnEntityDamage(EntityDamageEvent e);
    void OnPlayerChat(PlayerChatEvent e);
    void OnCommand(ModifierCommandEvent e);
    void OnFormResponse(FormResponseEvent e);
}

public abstract class FPixelModifierBase : IFPixelModifier
{
    protected IModifierContext Context { get; private set; } = null!;

    public virtual void OnEnable(IModifierContext context)
    {
        Context = context;
    }

    public virtual void OnDisable() { }
    public virtual void OnTick(TickEvent e) { }
    public virtual void OnPlayerJoin(PlayerJoinEvent e) { }
    public virtual void OnPlayerQuit(PlayerQuitEvent e) { }
    public virtual void OnBlockBreak(BlockBreakEvent e) { }
    public virtual void OnBlockPlace(BlockPlaceEvent e) { }
    public virtual void OnPlayerInteract(PlayerInteractEvent e) { }
    public virtual void OnEntityDamage(EntityDamageEvent e) { }
    public virtual void OnPlayerChat(PlayerChatEvent e) { }
    public virtual void OnCommand(ModifierCommandEvent e) { }
    public virtual void OnFormResponse(FormResponseEvent e) { }
}
