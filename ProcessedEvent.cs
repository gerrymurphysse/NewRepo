using System;

namespace CondorCCGUI
{
  public class ProcessedEvent
  {
    public DateTime AlertTime { get; set; }

    public DateTime TransTime { get; set; }

    public int AlarmState { get; set; }

    public long EventID { get; set; }
  }
}
