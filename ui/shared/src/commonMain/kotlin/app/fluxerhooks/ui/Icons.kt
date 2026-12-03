package app.fluxerhooks.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.CaretRight as CaretRightBold
import com.adamglin.phosphoricons.fill.ChatCircle as ChatCircleFill
import com.adamglin.phosphoricons.fill.CheckCircle as CheckCircleFill
import com.adamglin.phosphoricons.fill.Star as StarFill
import com.adamglin.phosphoricons.fill.User as UserFill
import com.adamglin.phosphoricons.fill.Warning as WarningFill
import com.adamglin.phosphoricons.fill.WarningCircle as WarningCircleFill
import com.adamglin.phosphoricons.regular.ArrowClockwise
import com.adamglin.phosphoricons.regular.Key
import com.adamglin.phosphoricons.regular.LinkBreak
import com.adamglin.phosphoricons.regular.CloudArrowDown
import com.adamglin.phosphoricons.regular.ImageSquare
import com.adamglin.phosphoricons.regular.ChatsTeardrop
import com.adamglin.phosphoricons.regular.ArrowCounterClockwise
import com.adamglin.phosphoricons.regular.ArrowDown
import com.adamglin.phosphoricons.regular.ArrowLeft
import com.adamglin.phosphoricons.regular.ArrowUp
import com.adamglin.phosphoricons.regular.At
import com.adamglin.phosphoricons.regular.CalendarBlank
import com.adamglin.phosphoricons.regular.CalendarDots
import com.adamglin.phosphoricons.regular.BracketsCurly
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.SpeakerHigh
import com.adamglin.phosphoricons.regular.Megaphone
import com.adamglin.phosphoricons.regular.Users
import com.adamglin.phosphoricons.regular.Shield
import com.adamglin.phosphoricons.regular.HardDrives
import com.adamglin.phosphoricons.regular.Leaf
import com.adamglin.phosphoricons.regular.BowlFood
import com.adamglin.phosphoricons.regular.GameController
import com.adamglin.phosphoricons.regular.Bicycle
import com.adamglin.phosphoricons.regular.Magnet
import com.adamglin.phosphoricons.regular.Heart
import com.adamglin.phosphoricons.regular.Flag
import com.adamglin.phosphoricons.regular.Files
import com.adamglin.phosphoricons.regular.Image
import com.adamglin.phosphoricons.regular.Gif
import com.adamglin.phosphoricons.regular.FilmStrip
import com.adamglin.phosphoricons.regular.MusicNote
import com.adamglin.phosphoricons.regular.EyeSlash
import com.adamglin.phosphoricons.regular.Crown
import com.adamglin.phosphoricons.regular.SignIn
import com.adamglin.phosphoricons.regular.SignOut
import com.adamglin.phosphoricons.regular.Sparkle
import com.adamglin.phosphoricons.regular.Power
import com.adamglin.phosphoricons.regular.Bookmarks
import com.adamglin.phosphoricons.regular.PushPin
import com.adamglin.phosphoricons.regular.DeviceMobile
import com.adamglin.phosphoricons.regular.Desktop
import com.adamglin.phosphoricons.regular.Timer
import com.adamglin.phosphoricons.regular.Play
import com.adamglin.phosphoricons.regular.HandWaving
import com.adamglin.phosphoricons.regular.GitCommit
import com.adamglin.phosphoricons.regular.ChartBar
import com.adamglin.phosphoricons.regular.Wrench
import com.adamglin.phosphoricons.regular.SquaresFour
import com.adamglin.phosphoricons.regular.Translate
import com.adamglin.phosphoricons.regular.CaretDown
import com.adamglin.phosphoricons.regular.ClipboardText
import com.adamglin.phosphoricons.regular.ClockCounterClockwise
import com.adamglin.phosphoricons.regular.PencilSimpleLine
import com.adamglin.phosphoricons.regular.UploadSimple
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.ClockClockwise
import com.adamglin.phosphoricons.regular.Lightning
import com.adamglin.phosphoricons.regular.Sun
import com.adamglin.phosphoricons.regular.CaretLeft
import com.adamglin.phosphoricons.regular.CaretRight
import com.adamglin.phosphoricons.regular.CaretUpDown
import com.adamglin.phosphoricons.regular.ChatCircle
import com.adamglin.phosphoricons.regular.Check
import com.adamglin.phosphoricons.regular.ChatsCircle
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.FileText
import com.adamglin.phosphoricons.regular.DotsThree
import com.adamglin.phosphoricons.regular.DownloadSimple
import com.adamglin.phosphoricons.regular.Eye
import com.adamglin.phosphoricons.regular.FloppyDisk
import com.adamglin.phosphoricons.regular.GearSix
import com.adamglin.phosphoricons.regular.Hash
import com.adamglin.phosphoricons.regular.Images
import com.adamglin.phosphoricons.regular.Info
import com.adamglin.phosphoricons.regular.LightbulbFilament
import com.adamglin.phosphoricons.regular.Link
import com.adamglin.phosphoricons.regular.Palette
import com.adamglin.phosphoricons.regular.PaperPlaneRight
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.Plus
import com.adamglin.phosphoricons.regular.Robot
import com.adamglin.phosphoricons.regular.ShareNetwork
import com.adamglin.phosphoricons.regular.Smiley
import com.adamglin.phosphoricons.regular.Star
import com.adamglin.phosphoricons.regular.Trash
import com.adamglin.phosphoricons.regular.User
import com.adamglin.phosphoricons.regular.Warning as WarningRegular
import com.adamglin.phosphoricons.regular.WarningCircle as WarningCircleRegular
import com.adamglin.phosphoricons.regular.WarningOctagon
import com.adamglin.phosphoricons.regular.X
import com.adamglin.phosphoricons.regular.Layout
import com.adamglin.phosphoricons.regular.TextT
import com.adamglin.phosphoricons.regular.Rows
import com.adamglin.phosphoricons.regular.Minus
import com.adamglin.phosphoricons.regular.Paperclip
import com.adamglin.phosphoricons.regular.CursorClick
import com.adamglin.phosphoricons.regular.ListBullets
import com.adamglin.phosphoricons.regular.HandTap
import com.adamglin.phosphoricons.regular.ArrowSquareIn
import com.adamglin.phosphoricons.regular.HourglassMedium
import com.adamglin.phosphoricons.fill.Snowflake as SnowflakeFill
import com.adamglin.phosphoricons.regular.ArrowCircleUp
import com.adamglin.phosphoricons.regular.ArrowSquareOut
import com.adamglin.phosphoricons.regular.ArrowsClockwise
import com.adamglin.phosphoricons.regular.Bug
import com.adamglin.phosphoricons.regular.Code
import com.adamglin.phosphoricons.regular.Cpu
import com.adamglin.phosphoricons.regular.GithubLogo
import com.adamglin.phosphoricons.regular.Package
import com.adamglin.phosphoricons.regular.Rocket
import com.adamglin.phosphoricons.regular.SealCheck
import com.adamglin.phosphoricons.regular.SlidersHorizontal
import com.adamglin.phosphoricons.regular.Snowflake
import com.adamglin.phosphoricons.regular.Tag
import com.adamglin.phosphoricons.regular.BookmarkSimple
import com.adamglin.phosphoricons.regular.Books
import com.adamglin.phosphoricons.regular.ChatText
import com.adamglin.phosphoricons.regular.ClockCountdown
import com.adamglin.phosphoricons.regular.CloudCheck
import com.adamglin.phosphoricons.regular.Command
import com.adamglin.phosphoricons.regular.DotsSixVertical
import com.adamglin.phosphoricons.regular.Keyboard
import com.adamglin.phosphoricons.regular.Monitor
import com.adamglin.phosphoricons.regular.SidebarSimple
import com.adamglin.phosphoricons.regular.TextAa
import com.adamglin.phosphoricons.regular.UserCircle
import com.adamglin.phosphoricons.regular.WebhooksLogo
import com.adamglin.phosphoricons.fill.Lightning as LightningFill

/**
 * Icônes de l'app : celles de la vraie interface de Fluxer (Phosphor), aux rôles des icônes
 * Material de DiscoAppHooks.
 */
object Ic {
    val Expand: ImageVector get() = PhosphorIcons.Regular.CaretDown
    val Error: ImageVector get() = PhosphorIcons.Fill.WarningCircleFill
    val Warning: ImageVector get() = PhosphorIcons.Fill.WarningFill
    val Edit: ImageVector get() = PhosphorIcons.Regular.PencilSimple
    val Duplicate: ImageVector get() = PhosphorIcons.Regular.Copy
    val Delete: ImageVector get() = PhosphorIcons.Regular.Trash
    val More: ImageVector get() = PhosphorIcons.Regular.DotsThree
    val Up: ImageVector get() = PhosphorIcons.Regular.ArrowUp
    val Down: ImageVector get() = PhosphorIcons.Regular.ArrowDown
    val Media: ImageVector get() = PhosphorIcons.Regular.Images
    val Mention: ImageVector get() = PhosphorIcons.Regular.At
    val Emoji: ImageVector get() = PhosphorIcons.Regular.Smiley
    val Select: ImageVector get() = PhosphorIcons.Regular.CaretUpDown
    val Check: ImageVector get() = PhosphorIcons.Regular.Check
    val ChevronRight: ImageVector get() = PhosphorIcons.Regular.CaretRight
    val ChevronLeft: ImageVector get() = PhosphorIcons.Regular.CaretLeft
    val Back: ImageVector get() = PhosphorIcons.Regular.ArrowLeft
    val Undo: ImageVector get() = PhosphorIcons.Regular.ArrowCounterClockwise
    val Redo: ImageVector get() = PhosphorIcons.Regular.ArrowClockwise
    val Send: ImageVector get() = PhosphorIcons.Regular.PaperPlaneRight
    val Editor: ImageVector get() = PhosphorIcons.Regular.ChatCircle
    val EditorSelected: ImageVector get() = PhosphorIcons.Fill.ChatCircleFill
    val You: ImageVector get() = PhosphorIcons.Regular.User
    val YouSelected: ImageVector get() = PhosphorIcons.Fill.UserFill
    val Preview: ImageVector get() = PhosphorIcons.Regular.Eye
    val Close: ImageVector get() = PhosphorIcons.Regular.X
    val Channel: ImageVector get() = PhosphorIcons.Regular.Hash
    val Import: ImageVector get() = PhosphorIcons.Regular.DownloadSimple
    val Link: ImageVector get() = PhosphorIcons.Regular.Link
    val Share: ImageVector get() = PhosphorIcons.Regular.ShareNetwork
    val Save: ImageVector get() = PhosphorIcons.Regular.FloppyDisk
    val Reset: ImageVector get() = PhosphorIcons.Regular.ArrowCounterClockwise
    val Settings: ImageVector get() = PhosphorIcons.Regular.GearSix
    val Add: ImageVector get() = PhosphorIcons.Regular.Plus
    val Bot: ImageVector get() = PhosphorIcons.Regular.Robot
    val Theme: ImageVector get() = PhosphorIcons.Regular.Palette
    val About: ImageVector get() = PhosphorIcons.Regular.Info
    val Forum: ImageVector get() = PhosphorIcons.Regular.ChatsCircle
    val Key: ImageVector get() = PhosphorIcons.Regular.Key
    val LinkBreak: ImageVector get() = PhosphorIcons.Regular.LinkBreak
    val Refresh: ImageVector get() = PhosphorIcons.Regular.ArrowClockwise
    val CloudDownload: ImageVector get() = PhosphorIcons.Regular.CloudArrowDown
    val Detect: ImageVector get() = PhosphorIcons.Regular.MagnifyingGlass
    val MediaChannel: ImageVector get() = PhosphorIcons.Regular.ImageSquare
    val Thread: ImageVector get() = PhosphorIcons.Regular.ChatsTeardrop
    /** CaretRight en gras (12 px) : pastille d'un fil, comme dans Fluxer. */
    val CaretBold: ImageVector get() = PhosphorIcons.Bold.CaretRightBold
    val File: ImageVector get() = PhosphorIcons.Regular.FileText

    val Calendar: ImageVector get() = PhosphorIcons.Regular.CalendarBlank
    val Clock: ImageVector get() = PhosphorIcons.Regular.Clock
    val Now: ImageVector get() = PhosphorIcons.Regular.Lightning
    val Later: ImageVector get() = PhosphorIcons.Regular.ClockClockwise
    val Morning: ImageVector get() = PhosphorIcons.Regular.Sun
    val Week: ImageVector get() = PhosphorIcons.Regular.CalendarDots
    val Paste: ImageVector get() = PhosphorIcons.Regular.ClipboardText
    val CheckCircle: ImageVector get() = PhosphorIcons.Fill.CheckCircleFill
    val Json: ImageVector get() = PhosphorIcons.Regular.BracketsCurly
    val Rename: ImageVector get() = PhosphorIcons.Regular.PencilSimpleLine
    val Restore: ImageVector get() = PhosphorIcons.Regular.ClockCounterClockwise
    val Export: ImageVector get() = PhosphorIcons.Regular.UploadSimple
    val Search: ImageVector get() = PhosphorIcons.Regular.MagnifyingGlass
    val Voice: ImageVector get() = PhosphorIcons.Regular.SpeakerHigh
    val Announcement: ImageVector get() = PhosphorIcons.Regular.Megaphone
    val Users: ImageVector get() = PhosphorIcons.Regular.Users
    val Shield: ImageVector get() = PhosphorIcons.Regular.Shield
    val Hash: ImageVector get() = PhosphorIcons.Regular.Hash
    val Server: ImageVector get() = PhosphorIcons.Regular.HardDrives
    /* Catégories du sélecteur d'émojis de Fluxer. */
    val Leaf: ImageVector get() = PhosphorIcons.Regular.Leaf
    val Food: ImageVector get() = PhosphorIcons.Regular.BowlFood
    val Game: ImageVector get() = PhosphorIcons.Regular.GameController
    val Travel: ImageVector get() = PhosphorIcons.Regular.Bicycle
    val Magnet: ImageVector get() = PhosphorIcons.Regular.Magnet
    val Heart: ImageVector get() = PhosphorIcons.Regular.Heart
    val Flag: ImageVector get() = PhosphorIcons.Regular.Flag
    val Files: ImageVector get() = PhosphorIcons.Regular.Files
    val Image: ImageVector get() = PhosphorIcons.Regular.Image
    val Gif: ImageVector get() = PhosphorIcons.Regular.Gif
    val Video: ImageVector get() = PhosphorIcons.Regular.FilmStrip
    val Audio: ImageVector get() = PhosphorIcons.Regular.MusicNote
    val Upload: ImageVector get() = PhosphorIcons.Regular.UploadSimple
    val EyeSlash: ImageVector get() = PhosphorIcons.Regular.EyeSlash
    val Crown: ImageVector get() = PhosphorIcons.Regular.Crown
    val Login: ImageVector get() = PhosphorIcons.Regular.SignIn
    val Logout: ImageVector get() = PhosphorIcons.Regular.SignOut
    val Sparkle: ImageVector get() = PhosphorIcons.Regular.Sparkle
    val Power: ImageVector get() = PhosphorIcons.Regular.Power
    val Bookmarks: ImageVector get() = PhosphorIcons.Regular.Bookmarks
    val PushPin: ImageVector get() = PhosphorIcons.Regular.PushPin
    val Phone: ImageVector get() = PhosphorIcons.Regular.DeviceMobile
    val Desktop: ImageVector get() = PhosphorIcons.Regular.Desktop
    val Timer: ImageVector get() = PhosphorIcons.Regular.Timer
    val Play: ImageVector get() = PhosphorIcons.Regular.Play
    val Wave: ImageVector get() = PhosphorIcons.Regular.HandWaving
    val Commit: ImageVector get() = PhosphorIcons.Regular.GitCommit
    val Chart: ImageVector get() = PhosphorIcons.Regular.ChartBar
    val Wrench: ImageVector get() = PhosphorIcons.Regular.Wrench
    val Templates: ImageVector get() = PhosphorIcons.Regular.SquaresFour
    val Language: ImageVector get() = PhosphorIcons.Regular.Translate
    val Star: ImageVector get() = PhosphorIcons.Regular.Star
    val StarFilled: ImageVector get() = PhosphorIcons.Fill.StarFill

    /* Mises à jour, journal des modifications, thèmes saisonniers. */
    val Update: ImageVector get() = PhosphorIcons.Regular.ArrowCircleUp
    val Download: ImageVector get() = PhosphorIcons.Regular.DownloadSimple
    val Install: ImageVector get() = PhosphorIcons.Regular.Package
    val Relaunch: ImageVector get() = PhosphorIcons.Regular.ArrowsClockwise
    val OpenPage: ImageVector get() = PhosphorIcons.Regular.ArrowSquareOut
    val Verified: ImageVector get() = PhosphorIcons.Regular.SealCheck
    val History: ImageVector get() = PhosphorIcons.Regular.ClockCounterClockwise
    val NewReleases: ImageVector get() = PhosphorIcons.Regular.Rocket
    val Tag: ImageVector get() = PhosphorIcons.Regular.Tag
    val Github: ImageVector get() = PhosphorIcons.Regular.GithubLogo
    val Code: ImageVector get() = PhosphorIcons.Regular.Code
    val KindFeature: ImageVector get() = PhosphorIcons.Regular.Sparkle
    val KindVisual: ImageVector get() = PhosphorIcons.Regular.Palette
    val KindChange: ImageVector get() = PhosphorIcons.Regular.SlidersHorizontal
    val KindFix: ImageVector get() = PhosphorIcons.Regular.Bug
    val KindTechnical: ImageVector get() = PhosphorIcons.Regular.Cpu
    /** Icône de FluxerHooks : l'éclair blanc sur fond indigo. */
    val App: ImageVector get() = PhosphorIcons.Fill.LightningFill
    val Snowflake: ImageVector get() = PhosphorIcons.Regular.Snowflake
    val SnowflakeFilled: ImageVector get() = PhosphorIcons.Fill.SnowflakeFill

    /* Composants (Components V2, boutons et menus) */
    val CompContainer: ImageVector get() = PhosphorIcons.Regular.Layout
    val CompText: ImageVector get() = PhosphorIcons.Regular.TextT
    val CompSection: ImageVector get() = PhosphorIcons.Regular.Rows
    val CompGallery: ImageVector get() = PhosphorIcons.Regular.Images
    val CompSeparator: ImageVector get() = PhosphorIcons.Regular.Minus
    val CompFile: ImageVector get() = PhosphorIcons.Regular.Paperclip
    val CompButtons: ImageVector get() = PhosphorIcons.Regular.CursorClick
    val CompSelect: ImageVector get() = PhosphorIcons.Regular.ListBullets
    val CompInteractive: ImageVector get() = PhosphorIcons.Regular.HandTap
    val CompEnter: ImageVector get() = PhosphorIcons.Regular.ArrowSquareIn
    val CompV2: ImageVector get() = PhosphorIcons.Regular.SquaresFour
    val ComingSoon: ImageVector get() = PhosphorIcons.Regular.HourglassMedium

    /* Alertes du markdown (`> [!NOTE]`…), comme AlertRenderer de Fluxer. */
    val AlertNote: ImageVector get() = PhosphorIcons.Regular.Info
    val AlertTip: ImageVector get() = PhosphorIcons.Regular.LightbulbFilament
    val AlertImportant: ImageVector get() = PhosphorIcons.Regular.WarningRegular
    val AlertWarning: ImageVector get() = PhosphorIcons.Regular.WarningOctagon
    val AlertCaution: ImageVector get() = PhosphorIcons.Regular.WarningCircleRegular

    /* bureau */
    val Library: ImageVector get() = PhosphorIcons.Regular.Books
    val Automations: ImageVector get() = PhosphorIcons.Regular.ClockCountdown
    val Account: ImageVector get() = PhosphorIcons.Regular.UserCircle
    val Keyboard: ImageVector get() = PhosphorIcons.Regular.Keyboard
    val Sidebar: ImageVector get() = PhosphorIcons.Regular.SidebarSimple
    val Synced: ImageVector get() = PhosphorIcons.Regular.CloudCheck
    val Webhook: ImageVector get() = PhosphorIcons.Regular.WebhooksLogo
    val TextContent: ImageVector get() = PhosphorIcons.Regular.TextAa
    val Grip: ImageVector get() = PhosphorIcons.Regular.DotsSixVertical
    val Message: ImageVector get() = PhosphorIcons.Regular.ChatText
    val Components: ImageVector get() = PhosphorIcons.Regular.SquaresFour
    val Command: ImageVector get() = PhosphorIcons.Regular.Command
    val Monitor: ImageVector get() = PhosphorIcons.Regular.Monitor
    val ArrowUp: ImageVector get() = PhosphorIcons.Regular.ArrowUp
    val ArrowDown: ImageVector get() = PhosphorIcons.Regular.ArrowDown
    val Backup: ImageVector get() = PhosphorIcons.Regular.BookmarkSimple
}
