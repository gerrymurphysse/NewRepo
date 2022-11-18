namespace CondorCCGUI
{
  public class SettingsHeartbeat
  {
    public string ID { get; set; }

    public string Description { get; set; }

    public int? IntervalMinutes { get; set; }

    public int? TimeoutMinutes { get; set; }

    public string Validate()
    {
      if (this.ID == null || this.ID.Length == 0)
        return "Heartbeat.ID";
      if (this.Description == null || this.Description.Length == 0)
        return "Heartbeat.Description";
      int? nullable = this.IntervalMinutes;
      int num1;
      if (nullable.HasValue)
      {
        nullable = this.IntervalMinutes;
        int num2 = 1;
        if (!(nullable.GetValueOrDefault() < num2 & nullable.HasValue))
        {
          nullable = this.IntervalMinutes;
          int num3 = 360;
          num1 = nullable.GetValueOrDefault() > num3 & nullable.HasValue ? 1 : 0;
          goto label_8;
        }
      }
      num1 = 1;
label_8:
      if (num1 != 0)
        return "Heartbeat.IntervalMinutes";
      nullable = this.TimeoutMinutes;
      int num4;
      if (nullable.HasValue)
      {
        nullable = this.TimeoutMinutes;
        int num2 = 5;
        if (!(nullable.GetValueOrDefault() < num2 & nullable.HasValue))
        {
          nullable = this.TimeoutMinutes;
          int num3 = 1440;
          num4 = nullable.GetValueOrDefault() > num3 & nullable.HasValue ? 1 : 0;
          goto label_14;
        }
      }
      num4 = 1;
label_14:
      return num4 != 0 ? "Heartbeat.TimeoutMinutes" : string.Empty;
    }
  }
}
