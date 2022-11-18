using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Data;
using System.Drawing;
using System.Linq;
using System.Dynamic;
using System.Text;
using System.Threading.Tasks;
using System.Xml;
using System.Xml.Serialization;
using System.Windows.Forms;
using Newtonsoft.Json;
using System.IO;
using Newtonsoft.Json.Linq;
using CondorCCGUI.Properties;
using static System.Windows.Forms.VisualStyles.VisualStyleElement.ProgressBar;
using static System.Windows.Forms.VisualStyles.VisualStyleElement;
using System.Xml.Linq;

namespace CondorCCGUI
{
    public partial class Form1 : Form
    {

        public Form1()
        {
            InitializeComponent();

            //Nothing Here

        }
        private void update_Textbox_json(Settings setting1)
        {

            textBox1.Text = setting1.Device.Name;
            textBox2.Text = setting1.Device.ID.ToString();
            textBox4.Text = setting1.Heartbeat.ID.ToString();
            textBox5.Text = setting1.Heartbeat.Description.ToString();
        }

        private void update_Textbox_xml(Config config)
        {

            textBox1.Text = config.EcoAlarmSettings.SiteName.ToString();
            textBox2.Text = config.EcoAlarmSettings.SiteID.ToString();
            textBox6.Text = config.EcoAlarmSettings.SiteChecksum.ToString();
            // check ID field is blank and if so call to fill it
            if (textBox4 == null)
            {
                generateGUID();
            }
            textBox5.Text = config.ClientHeartbeat.ClientID.ToString();
            textBox8.Text = config.ClientHeartbeat.Interval.ToString();
            textBox9.Text = "30";
        }
        private void button1_Click(object sender, EventArgs e)
        {
            dynamic setting2 = new dynamic[10];

            setting2[0] = new ExpandoObject();

            setting2[0].SSLCertificateVerification = false;
            setting2[0].Device = new ExpandoObject();
            setting2[0].Device.Name = textBox1.Text;
            setting2[0].Device.ID = textBox2.Text;
            setting2[0].Device.Checksum = textBox6.Text;


            //generate heartbeat json
            setting2[0].Heartbeat = new ExpandoObject();
            setting2[0].Heartbeat.ID = textBox4.Text;
            setting2[0].Heartbeat.Description = textBox5.Text;
            setting2[0].Heartbeat.IntervalMinutes = textBox8.Text;
            setting2[0].Heartbeat.TimeoutMinutes = textBox9.Text;

            //generate CC json
            setting2[0].CC = new ExpandoObject();
            setting2[0].CC.UseHttp = textBox2.Text;

            string jsonOut = JsonConvert.SerializeObject(setting2, Newtonsoft.Json.Formatting.Indented);
            textBox3.Text = jsonOut;
        }

        private void button2_Click(object sender, EventArgs e)
        {
            generateGUID();
        }
        private void generateGUID()
        {
            Guid HBGuid = Guid.NewGuid();
            textBox4.Text = HBGuid.ToString();
        }
        private void openToolStripMenuItem_Click(object sender, EventArgs e)
        {
            OpenFileDialog openFileDialog1 = new OpenFileDialog
            {
                InitialDirectory = @"C:\",
                Title = "Browse json config Files",

                CheckFileExists = true,
                CheckPathExists = true,

                DefaultExt = "json",
                Filter = "json files (*.json)|*.json",
                FilterIndex = 2,
                RestoreDirectory = true,

                ReadOnlyChecked = true,
                ShowReadOnly = true
            };

            if (openFileDialog1.ShowDialog() == DialogResult.OK)
            {
                string file = openFileDialog1.FileName;
                try
                {
                    string text = File.ReadAllText(file);
                    //size = text.Length;
                    Settings setting1 = JsonConvert.DeserializeObject<Settings>(text);
                    update_Textbox_json(setting1);
                    

                }
                catch (IOException)
                {
                }

                //Settings setting1 = JsonConvert.DeserializeObject<Settings>(File.ReadAllText(openFileDialog1.FileName));
            }

        }

        private void toolStripMenuItem1_Click(object sender, EventArgs e)
        {
            OpenFileDialog openFileDialog1 = new OpenFileDialog
            {
                InitialDirectory = @"C:\",
                Title = "Browse XML config Files",

                CheckFileExists = true,
                CheckPathExists = true,

                DefaultExt = "xml",
                Filter = "xml files (*.xml)|*.xml",
                FilterIndex = 2,
                RestoreDirectory = true,

                ReadOnlyChecked = true,
                ShowReadOnly = true
            };

            if (openFileDialog1.ShowDialog() == DialogResult.OK)
            {
                string file = openFileDialog1.FileName;
                

                    // Now we can read the serialized book ...  
                    System.Xml.Serialization.XmlSerializer reader =
                        new System.Xml.Serialization.XmlSerializer(typeof(Config));
                    System.IO.StreamReader file1 = new System.IO.StreamReader(file);
                    Config config = (Config)reader.Deserialize(file1);
                    file1.Close();

                    Console.WriteLine(config.EcoAlarmSettings.SiteName.ToString());

                update_Textbox_xml(config);
                



               

                //Settings setting1 = JsonConvert.DeserializeObject<Settings>(File.ReadAllText(openFileDialog1.FileName));
            }
        }
    }
}
