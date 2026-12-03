package app.fluxerhooks.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.DropSlash as DropSlashBold
import com.adamglin.phosphoricons.bold.ArrowCircleUp as ArrowCircleUpBold
import com.adamglin.phosphoricons.bold.ArrowClockwise as ArrowClockwiseBold
import com.adamglin.phosphoricons.bold.ArrowCounterClockwise as ArrowCounterClockwiseBold
import com.adamglin.phosphoricons.bold.ArrowDown as ArrowDownBold
import com.adamglin.phosphoricons.bold.ArrowLeft as ArrowLeftBold
import com.adamglin.phosphoricons.bold.ArrowSquareIn as ArrowSquareInBold
import com.adamglin.phosphoricons.bold.ArrowSquareOut as ArrowSquareOutBold
import com.adamglin.phosphoricons.bold.ArrowUp as ArrowUpBold
import com.adamglin.phosphoricons.bold.ArrowsClockwise as ArrowsClockwiseBold
import com.adamglin.phosphoricons.bold.At as AtBold
import com.adamglin.phosphoricons.bold.Bicycle as BicycleBold
import com.adamglin.phosphoricons.bold.BookmarkSimple as BookmarkSimpleBold
import com.adamglin.phosphoricons.bold.Bookmarks as BookmarksBold
import com.adamglin.phosphoricons.bold.Books as BooksBold
import com.adamglin.phosphoricons.bold.BowlFood as BowlFoodBold
import com.adamglin.phosphoricons.bold.BracketsCurly as BracketsCurlyBold
import com.adamglin.phosphoricons.bold.Broom as BroomBold
import com.adamglin.phosphoricons.bold.Bug as BugBold
import com.adamglin.phosphoricons.bold.CalendarBlank as CalendarBlankBold
import com.adamglin.phosphoricons.bold.CalendarDots as CalendarDotsBold
import com.adamglin.phosphoricons.bold.CaretCircleDown as CaretCircleDownBold
import com.adamglin.phosphoricons.bold.CaretDown as CaretDownBold
import com.adamglin.phosphoricons.bold.CaretLeft as CaretLeftBold
import com.adamglin.phosphoricons.bold.CaretUpDown as CaretUpDownBold
import com.adamglin.phosphoricons.bold.ChartBar as ChartBarBold
import com.adamglin.phosphoricons.bold.ChatCircle as ChatCircleBold
import com.adamglin.phosphoricons.bold.ChatText as ChatTextBold
import com.adamglin.phosphoricons.bold.ChatsCircle as ChatsCircleBold
import com.adamglin.phosphoricons.bold.ChatsTeardrop as ChatsTeardropBold
import com.adamglin.phosphoricons.bold.Check as CheckBold
import com.adamglin.phosphoricons.bold.ClipboardText as ClipboardTextBold
import com.adamglin.phosphoricons.bold.Clock as ClockBold
import com.adamglin.phosphoricons.bold.ClockClockwise as ClockClockwiseBold
import com.adamglin.phosphoricons.bold.ClockCountdown as ClockCountdownBold
import com.adamglin.phosphoricons.bold.ClockCounterClockwise as ClockCounterClockwiseBold
import com.adamglin.phosphoricons.bold.CloudArrowDown as CloudArrowDownBold
import com.adamglin.phosphoricons.bold.CloudCheck as CloudCheckBold
import com.adamglin.phosphoricons.bold.Code as CodeBold
import com.adamglin.phosphoricons.bold.Command as CommandBold
import com.adamglin.phosphoricons.bold.Cookie as CookieBold
import com.adamglin.phosphoricons.bold.Copy as CopyBold
import com.adamglin.phosphoricons.bold.Cpu as CpuBold
import com.adamglin.phosphoricons.bold.Crown as CrownBold
import com.adamglin.phosphoricons.bold.CursorClick as CursorClickBold
import com.adamglin.phosphoricons.bold.Desktop as DesktopBold
import com.adamglin.phosphoricons.bold.DeviceMobile as DeviceMobileBold
import com.adamglin.phosphoricons.bold.DotsSixVertical as DotsSixVerticalBold
import com.adamglin.phosphoricons.bold.DotsThree as DotsThreeBold
import com.adamglin.phosphoricons.bold.DownloadSimple as DownloadSimpleBold
import com.adamglin.phosphoricons.bold.Eye as EyeBold
import com.adamglin.phosphoricons.bold.EyeSlash as EyeSlashBold
import com.adamglin.phosphoricons.bold.FileText as FileTextBold
import com.adamglin.phosphoricons.bold.Files as FilesBold
import com.adamglin.phosphoricons.bold.FilmStrip as FilmStripBold
import com.adamglin.phosphoricons.bold.Flag as FlagBold
import com.adamglin.phosphoricons.bold.FloppyDisk as FloppyDiskBold
import com.adamglin.phosphoricons.bold.GameController as GameControllerBold
import com.adamglin.phosphoricons.bold.GearSix as GearSixBold
import com.adamglin.phosphoricons.bold.Gif as GifBold
import com.adamglin.phosphoricons.bold.GitCommit as GitCommitBold
import com.adamglin.phosphoricons.bold.GithubLogo as GithubLogoBold
import com.adamglin.phosphoricons.bold.HandTap as HandTapBold
import com.adamglin.phosphoricons.bold.HandWaving as HandWavingBold
import com.adamglin.phosphoricons.bold.HardDrives as HardDrivesBold
import com.adamglin.phosphoricons.bold.Hash as HashBold
import com.adamglin.phosphoricons.bold.Heart as HeartBold
import com.adamglin.phosphoricons.bold.HourglassMedium as HourglassMediumBold
import com.adamglin.phosphoricons.bold.Image as ImageBold
import com.adamglin.phosphoricons.bold.ImageSquare as ImageSquareBold
import com.adamglin.phosphoricons.bold.Images as ImagesBold
import com.adamglin.phosphoricons.bold.Info as InfoBold
import com.adamglin.phosphoricons.bold.Key as KeyBold
import com.adamglin.phosphoricons.bold.Keyboard as KeyboardBold
import com.adamglin.phosphoricons.bold.Layout as LayoutBold
import com.adamglin.phosphoricons.bold.Leaf as LeafBold
import com.adamglin.phosphoricons.bold.LightbulbFilament as LightbulbFilamentBold
import com.adamglin.phosphoricons.bold.Lightning as LightningBold
import com.adamglin.phosphoricons.bold.Link as LinkBold
import com.adamglin.phosphoricons.bold.LinkBreak as LinkBreakBold
import com.adamglin.phosphoricons.bold.Magnet as MagnetBold
import com.adamglin.phosphoricons.bold.MagnifyingGlass as MagnifyingGlassBold
import com.adamglin.phosphoricons.bold.Megaphone as MegaphoneBold
import com.adamglin.phosphoricons.bold.Minus as MinusBold
import com.adamglin.phosphoricons.bold.Monitor as MonitorBold
import com.adamglin.phosphoricons.bold.MusicNote as MusicNoteBold
import com.adamglin.phosphoricons.bold.Package as PackageBold
import com.adamglin.phosphoricons.bold.Palette as PaletteBold
import com.adamglin.phosphoricons.bold.PaperPlaneRight as PaperPlaneRightBold
import com.adamglin.phosphoricons.bold.Paperclip as PaperclipBold
import com.adamglin.phosphoricons.bold.PencilSimple as PencilSimpleBold
import com.adamglin.phosphoricons.bold.PencilSimpleLine as PencilSimpleLineBold
import com.adamglin.phosphoricons.bold.Play as PlayBold
import com.adamglin.phosphoricons.bold.Plus as PlusBold
import com.adamglin.phosphoricons.bold.Power as PowerBold
import com.adamglin.phosphoricons.bold.PushPin as PushPinBold
import com.adamglin.phosphoricons.bold.Robot as RobotBold
import com.adamglin.phosphoricons.bold.Rocket as RocketBold
import com.adamglin.phosphoricons.bold.Rows as RowsBold
import com.adamglin.phosphoricons.bold.SealCheck as SealCheckBold
import com.adamglin.phosphoricons.bold.SealWarning as SealWarningBold
import com.adamglin.phosphoricons.bold.ShareNetwork as ShareNetworkBold
import com.adamglin.phosphoricons.bold.Shield as ShieldBold
import com.adamglin.phosphoricons.bold.SidebarSimple as SidebarSimpleBold
import com.adamglin.phosphoricons.bold.SignIn as SignInBold
import com.adamglin.phosphoricons.bold.SignOut as SignOutBold
import com.adamglin.phosphoricons.bold.SlidersHorizontal as SlidersHorizontalBold
import com.adamglin.phosphoricons.bold.Smiley as SmileyBold
import com.adamglin.phosphoricons.bold.Snowflake as SnowflakeBold
import com.adamglin.phosphoricons.bold.Sparkle as SparkleBold
import com.adamglin.phosphoricons.bold.SpeakerHigh as SpeakerHighBold
import com.adamglin.phosphoricons.bold.SquaresFour as SquaresFourBold
import com.adamglin.phosphoricons.bold.Stack as StackBold
import com.adamglin.phosphoricons.bold.Star as StarBold
import com.adamglin.phosphoricons.bold.Sun as SunBold
import com.adamglin.phosphoricons.bold.Tag as TagBold
import com.adamglin.phosphoricons.bold.TextAa as TextAaBold
import com.adamglin.phosphoricons.bold.TextT as TextTBold
import com.adamglin.phosphoricons.bold.Timer as TimerBold
import com.adamglin.phosphoricons.bold.Translate as TranslateBold
import com.adamglin.phosphoricons.bold.Trash as TrashBold
import com.adamglin.phosphoricons.bold.TrayArrowDown as TrayArrowDownBold
import com.adamglin.phosphoricons.bold.TrayArrowUp as TrayArrowUpBold
import com.adamglin.phosphoricons.bold.UploadSimple as UploadSimpleBold
import com.adamglin.phosphoricons.bold.User as UserBold
import com.adamglin.phosphoricons.bold.UserCircle as UserCircleBold
import com.adamglin.phosphoricons.bold.Users as UsersBold
import com.adamglin.phosphoricons.bold.Warning as WarningBold
import com.adamglin.phosphoricons.bold.WarningOctagon as WarningOctagonBold
import com.adamglin.phosphoricons.bold.WebhooksLogo as WebhooksLogoBold
import com.adamglin.phosphoricons.bold.Wrench as WrenchBold
import com.adamglin.phosphoricons.bold.X as XBold
import com.adamglin.phosphoricons.bold.CaretRight as CaretRightBold
import com.adamglin.phosphoricons.fill.ChatCircle as ChatCircleFill
import com.adamglin.phosphoricons.fill.CheckCircle as CheckCircleFill
import com.adamglin.phosphoricons.fill.Star as StarFill
import com.adamglin.phosphoricons.fill.User as UserFill
import com.adamglin.phosphoricons.fill.Warning as WarningFill
import com.adamglin.phosphoricons.fill.WarningCircle as WarningCircleFill
import com.adamglin.phosphoricons.fill.Snowflake as SnowflakeFill

/**
 * Icônes de l'app : celles de la vraie interface de Fluxer (Phosphor), aux rôles des icônes
 * Material de DiscoAppHooks.
 */
object Ic {
    val Expand: ImageVector get() = PhosphorIcons.Bold.CaretDownBold
    val Error: ImageVector get() = PhosphorIcons.Fill.WarningCircleFill
    val Warning: ImageVector get() = PhosphorIcons.Fill.WarningFill
    val Edit: ImageVector get() = PhosphorIcons.Bold.PencilSimpleBold
    val Duplicate: ImageVector get() = PhosphorIcons.Bold.CopyBold
    val Delete: ImageVector get() = PhosphorIcons.Bold.TrashBold
    val More: ImageVector get() = PhosphorIcons.Bold.DotsThreeBold
    val Up: ImageVector get() = PhosphorIcons.Bold.ArrowUpBold
    val Down: ImageVector get() = PhosphorIcons.Bold.ArrowDownBold
    val Media: ImageVector get() = PhosphorIcons.Bold.ImagesBold
    val Mention: ImageVector get() = PhosphorIcons.Bold.AtBold
    val Emoji: ImageVector get() = PhosphorIcons.Bold.SmileyBold
    val Select: ImageVector get() = PhosphorIcons.Bold.CaretUpDownBold
    val Check: ImageVector get() = PhosphorIcons.Bold.CheckBold
    val ChevronRight: ImageVector get() = PhosphorIcons.Bold.CaretRightBold
    val ChevronLeft: ImageVector get() = PhosphorIcons.Bold.CaretLeftBold
    val Back: ImageVector get() = PhosphorIcons.Bold.ArrowLeftBold
    val Undo: ImageVector get() = PhosphorIcons.Bold.ArrowCounterClockwiseBold
    val Redo: ImageVector get() = PhosphorIcons.Bold.ArrowClockwiseBold
    val Send: ImageVector get() = PhosphorIcons.Bold.PaperPlaneRightBold
    val Editor: ImageVector get() = PhosphorIcons.Bold.ChatCircleBold
    val EditorSelected: ImageVector get() = PhosphorIcons.Fill.ChatCircleFill
    val You: ImageVector get() = PhosphorIcons.Bold.UserBold
    val YouSelected: ImageVector get() = PhosphorIcons.Fill.UserFill
    val Preview: ImageVector get() = PhosphorIcons.Bold.EyeBold
    val Close: ImageVector get() = PhosphorIcons.Bold.XBold
    val Channel: ImageVector get() = PhosphorIcons.Bold.HashBold
    val Import: ImageVector get() = PhosphorIcons.Bold.TrayArrowDownBold
    val Link: ImageVector get() = PhosphorIcons.Bold.LinkBold
    val Share: ImageVector get() = PhosphorIcons.Bold.ShareNetworkBold
    val Save: ImageVector get() = PhosphorIcons.Bold.FloppyDiskBold
    val Reset: ImageVector get() = PhosphorIcons.Bold.BroomBold
    val Settings: ImageVector get() = PhosphorIcons.Bold.GearSixBold
    val Add: ImageVector get() = PhosphorIcons.Bold.PlusBold
    val Bot: ImageVector get() = PhosphorIcons.Bold.RobotBold
    val Theme: ImageVector get() = PhosphorIcons.Bold.PaletteBold
    val About: ImageVector get() = PhosphorIcons.Bold.InfoBold
    val Forum: ImageVector get() = PhosphorIcons.Bold.ChatsCircleBold
    val Key: ImageVector get() = PhosphorIcons.Bold.KeyBold
    val LinkBreak: ImageVector get() = PhosphorIcons.Bold.LinkBreakBold
    val Refresh: ImageVector get() = PhosphorIcons.Bold.ArrowsClockwiseBold
    val CloudDownload: ImageVector get() = PhosphorIcons.Bold.CloudArrowDownBold
    val Detect: ImageVector get() = PhosphorIcons.Bold.MagnifyingGlassBold
    val MediaChannel: ImageVector get() = PhosphorIcons.Bold.ImageSquareBold
    val Thread: ImageVector get() = PhosphorIcons.Bold.ChatsTeardropBold
    /** CaretRight en gras (12 px) : pastille d'un fil, comme dans Fluxer. */
    val CaretBold: ImageVector get() = PhosphorIcons.Bold.CaretRightBold
    val File: ImageVector get() = PhosphorIcons.Bold.FileTextBold

    val Calendar: ImageVector get() = PhosphorIcons.Bold.CalendarBlankBold
    val Clock: ImageVector get() = PhosphorIcons.Bold.ClockBold
    val Now: ImageVector get() = PhosphorIcons.Bold.LightningBold
    val Later: ImageVector get() = PhosphorIcons.Bold.ClockClockwiseBold
    val Morning: ImageVector get() = PhosphorIcons.Bold.SunBold
    val Week: ImageVector get() = PhosphorIcons.Bold.CalendarDotsBold
    val Paste: ImageVector get() = PhosphorIcons.Bold.ClipboardTextBold
    val CheckCircle: ImageVector get() = PhosphorIcons.Fill.CheckCircleFill
    val Json: ImageVector get() = PhosphorIcons.Bold.BracketsCurlyBold
    val Rename: ImageVector get() = PhosphorIcons.Bold.PencilSimpleLineBold
    val Restore: ImageVector get() = PhosphorIcons.Bold.ClockCounterClockwiseBold
    val Export: ImageVector get() = PhosphorIcons.Bold.TrayArrowUpBold
    val Search: ImageVector get() = PhosphorIcons.Bold.MagnifyingGlassBold
    val Voice: ImageVector get() = PhosphorIcons.Bold.SpeakerHighBold
    val Announcement: ImageVector get() = PhosphorIcons.Bold.MegaphoneBold
    val Users: ImageVector get() = PhosphorIcons.Bold.UsersBold
    val Shield: ImageVector get() = PhosphorIcons.Bold.ShieldBold
    val Hash: ImageVector get() = PhosphorIcons.Bold.HashBold
    val Server: ImageVector get() = PhosphorIcons.Bold.HardDrivesBold
    /* Catégories du sélecteur d'émojis de Fluxer. */
    val Leaf: ImageVector get() = PhosphorIcons.Bold.LeafBold
    val Food: ImageVector get() = PhosphorIcons.Bold.BowlFoodBold
    val Game: ImageVector get() = PhosphorIcons.Bold.GameControllerBold
    val Travel: ImageVector get() = PhosphorIcons.Bold.BicycleBold
    val Magnet: ImageVector get() = PhosphorIcons.Bold.MagnetBold
    val Heart: ImageVector get() = PhosphorIcons.Bold.HeartBold
    val Flag: ImageVector get() = PhosphorIcons.Bold.FlagBold
    val Files: ImageVector get() = PhosphorIcons.Bold.FilesBold
    val Image: ImageVector get() = PhosphorIcons.Bold.ImageBold
    val Gif: ImageVector get() = PhosphorIcons.Bold.GifBold
    val Video: ImageVector get() = PhosphorIcons.Bold.FilmStripBold
    val Audio: ImageVector get() = PhosphorIcons.Bold.MusicNoteBold
    val Upload: ImageVector get() = PhosphorIcons.Bold.UploadSimpleBold
    val EyeSlash: ImageVector get() = PhosphorIcons.Bold.EyeSlashBold
    val Crown: ImageVector get() = PhosphorIcons.Bold.CrownBold
    val Login: ImageVector get() = PhosphorIcons.Bold.SignInBold
    val Logout: ImageVector get() = PhosphorIcons.Bold.SignOutBold
    val Sparkle: ImageVector get() = PhosphorIcons.Bold.SparkleBold
    val Power: ImageVector get() = PhosphorIcons.Bold.PowerBold
    val Bookmarks: ImageVector get() = PhosphorIcons.Bold.BookmarksBold
    val PushPin: ImageVector get() = PhosphorIcons.Bold.PushPinBold
    val Phone: ImageVector get() = PhosphorIcons.Bold.DeviceMobileBold
    val Desktop: ImageVector get() = PhosphorIcons.Bold.DesktopBold
    val Timer: ImageVector get() = PhosphorIcons.Bold.TimerBold
    val Play: ImageVector get() = PhosphorIcons.Bold.PlayBold
    val Wave: ImageVector get() = PhosphorIcons.Bold.HandWavingBold
    val Commit: ImageVector get() = PhosphorIcons.Bold.GitCommitBold
    val Chart: ImageVector get() = PhosphorIcons.Bold.ChartBarBold
    val Wrench: ImageVector get() = PhosphorIcons.Bold.WrenchBold
    val Templates: ImageVector get() = PhosphorIcons.Bold.StackBold
    val Language: ImageVector get() = PhosphorIcons.Bold.TranslateBold
    val Star: ImageVector get() = PhosphorIcons.Bold.StarBold
    val StarFilled: ImageVector get() = PhosphorIcons.Fill.StarFill

    /* Mises à jour, journal des modifications, thèmes saisonniers. */
    val Update: ImageVector get() = PhosphorIcons.Bold.ArrowCircleUpBold
    val Download: ImageVector get() = PhosphorIcons.Bold.DownloadSimpleBold
    val Install: ImageVector get() = PhosphorIcons.Bold.PackageBold
    val Relaunch: ImageVector get() = PhosphorIcons.Bold.ArrowsClockwiseBold
    val OpenPage: ImageVector get() = PhosphorIcons.Bold.ArrowSquareOutBold
    val Verified: ImageVector get() = PhosphorIcons.Bold.SealCheckBold
    val History: ImageVector get() = PhosphorIcons.Bold.ClockCounterClockwiseBold
    val NewReleases: ImageVector get() = PhosphorIcons.Bold.RocketBold
    val Tag: ImageVector get() = PhosphorIcons.Bold.TagBold
    val Github: ImageVector get() = PhosphorIcons.Bold.GithubLogoBold
    val Code: ImageVector get() = PhosphorIcons.Bold.CodeBold
    val KindFeature: ImageVector get() = PhosphorIcons.Bold.SparkleBold
    val KindVisual: ImageVector get() = PhosphorIcons.Bold.PaletteBold
    val KindChange: ImageVector get() = PhosphorIcons.Bold.SlidersHorizontalBold
    val KindFix: ImageVector get() = PhosphorIcons.Bold.BugBold
    val KindTechnical: ImageVector get() = PhosphorIcons.Bold.CpuBold
    /** Icône de FluxerHooks : l'éclair blanc sur fond indigo. */
    val App: ImageVector get() = PhosphorIcons.Bold.CookieBold
    val Snowflake: ImageVector get() = PhosphorIcons.Bold.SnowflakeBold
    val SnowflakeFilled: ImageVector get() = PhosphorIcons.Fill.SnowflakeFill

    /* Composants (Components V2, boutons et menus) */
    val CompContainer: ImageVector get() = PhosphorIcons.Bold.LayoutBold
    val CompText: ImageVector get() = PhosphorIcons.Bold.TextTBold
    val CompSection: ImageVector get() = PhosphorIcons.Bold.RowsBold
    val CompGallery: ImageVector get() = PhosphorIcons.Bold.ImagesBold
    val CompSeparator: ImageVector get() = PhosphorIcons.Bold.MinusBold
    val CompFile: ImageVector get() = PhosphorIcons.Bold.PaperclipBold
    val CompButtons: ImageVector get() = PhosphorIcons.Bold.CursorClickBold
    val CompSelect: ImageVector get() = PhosphorIcons.Bold.CaretCircleDownBold
    val CompInteractive: ImageVector get() = PhosphorIcons.Bold.HandTapBold
    val CompEnter: ImageVector get() = PhosphorIcons.Bold.ArrowSquareInBold
    val CompV2: ImageVector get() = PhosphorIcons.Bold.SquaresFourBold
    val ComingSoon: ImageVector get() = PhosphorIcons.Bold.HourglassMediumBold

    /* Alertes du markdown (`> [!NOTE]`…), comme AlertRenderer de Fluxer. */
    val AlertNote: ImageVector get() = PhosphorIcons.Bold.InfoBold
    val AlertTip: ImageVector get() = PhosphorIcons.Bold.LightbulbFilamentBold
    val AlertImportant: ImageVector get() = PhosphorIcons.Bold.SealWarningBold
    val AlertWarning: ImageVector get() = PhosphorIcons.Bold.WarningBold
    val AlertCaution: ImageVector get() = PhosphorIcons.Bold.WarningOctagonBold

    /* bureau */
    val Library: ImageVector get() = PhosphorIcons.Bold.BooksBold
    val Automations: ImageVector get() = PhosphorIcons.Bold.ClockCountdownBold
    val Account: ImageVector get() = PhosphorIcons.Bold.UserCircleBold
    val Keyboard: ImageVector get() = PhosphorIcons.Bold.KeyboardBold
    val Sidebar: ImageVector get() = PhosphorIcons.Bold.SidebarSimpleBold
    val Synced: ImageVector get() = PhosphorIcons.Bold.CloudCheckBold
    val Webhook: ImageVector get() = PhosphorIcons.Bold.WebhooksLogoBold
    val TextContent: ImageVector get() = PhosphorIcons.Bold.TextAaBold
    val Grip: ImageVector get() = PhosphorIcons.Bold.DotsSixVerticalBold
    val Message: ImageVector get() = PhosphorIcons.Bold.ChatTextBold
    val Components: ImageVector get() = PhosphorIcons.Bold.SquaresFourBold
    val Command: ImageVector get() = PhosphorIcons.Bold.CommandBold
    val Monitor: ImageVector get() = PhosphorIcons.Bold.MonitorBold
    val ArrowUp: ImageVector get() = PhosphorIcons.Bold.ArrowUpBold
    val ArrowDown: ImageVector get() = PhosphorIcons.Bold.ArrowDownBold
    val Backup: ImageVector get() = PhosphorIcons.Bold.BookmarkSimpleBold
    val NoColor: ImageVector get() = PhosphorIcons.Bold.DropSlashBold
}
