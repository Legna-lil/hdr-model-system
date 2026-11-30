import io
import unittest
from pathlib import Path
from PIL import Image, ImageDraw, ImageOps
from fastapi.testclient import TestClient
from api.main import app
from mnist_lenet.sequence import split_digits, recognize_sequence


class SequenceTests(unittest.TestCase):
    def test_scattered_recognition_uses_two_dimensions_and_real_weights(self):
        import pyarrow.parquet as pq
        root = Path(__file__).resolve().parents[1]
        samples = pq.read_table(root/'data/mnist/test-00000-of-00001.parquet').to_pydict()
        image = Image.new('L', (390, 250), 'white')
        positions = [(15, 15), (155, 32), (32, 150), (167, 166)]
        for digit, (x, y) in zip('0127', positions):
            source = Image.open(io.BytesIO(samples['image'][samples['label'].index(int(digit))]['bytes'])).convert('L')
            image.paste(ImageOps.invert(source).resize((60, 60)), (x,y))
        image.putpixel((360,240), 0)
        def file(source):
            buffer = io.BytesIO()
            source.save(buffer,'PNG')
            return {'file': ('digits.png',buffer.getvalue(),'image/png')}
        with TestClient(app) as client:
            for source in (image, ImageOps.invert(image)):
                response = client.post('/predict-scattered', files=file(source))
                self.assertEqual(response.status_code, 200, response.text)
                result = response.json()
                self.assertEqual(result['text'], '0127')
                for d, (x,y) in zip(result['digits'], positions):
                    l,t,r,b=d['box']
                    self.assertTrue(x<=l<r<=x+60 and y<=t<b<=y+60, d['box'])
                    self.assertEqual(d['modelId'], result['modelId'])
            self.assertEqual(client.post('/predict-scattered',files=file(Image.new('L',(100,100),'white'))).status_code,400)

    def test_ordered_upload_uses_request_order_for_separate_images(self):
        import pyarrow.parquet as pq
        root = Path(__file__).resolve().parents[1]
        samples = pq.read_table(root/'data/mnist/test-00000-of-00001.parquet').to_pydict()
        files = []
        for digit, placement in zip('01234', [(180, 160), (16, 20), (175, 160), (175, 20), (95, 90)]):
            sample = Image.open(io.BytesIO(samples['image'][samples['label'].index(int(digit))]['bytes']))
            canvas = Image.new('L', (250, 250), 'white')
            canvas.paste(ImageOps.invert(sample.convert('L')).resize((50, 50)), placement)
            buffer = io.BytesIO()
            canvas.save(buffer, 'PNG')
            files.append(('files', ('digit.png', buffer.getvalue(), 'image/png')))
        with TestClient(app) as client:
            response = client.post('/predict-ordered', files=files)
            self.assertEqual(response.status_code, 200, response.text)
            result = response.json()
            self.assertEqual(result['text'], '01234')
            self.assertTrue(all(d['modelId'] == result['modelId'] for d in result['digits']))
            self.assertEqual(client.post('/predict-ordered', files=files + files).status_code, 400)
            self.assertEqual(client.post('/predict-ordered',
                files=[('files', ('invalid.png', b'bad', 'image/png'))]).status_code, 400)

    def test_sequence_joins_each_segment_without_integer_conversion(self):
        image = Image.new('RGB', (240, 80), 'white')
        draw = ImageDraw.Draw(image)
        for x in (20,80,160): draw.rectangle((x,20,x+10,60),fill='black')
        class FixturePredictor:
            def __init__(self): self.values = iter([0,1,2])
            def predict(self, image):
                digit = next(self.values)
                return {'prediction': digit, 'confidence': 1.0, 'probabilities': [float(i==digit) for i in range(10)]}
        result = recognize_sequence(FixturePredictor(),image,'fixture')
        self.assertEqual(result['text'],'012')
        self.assertEqual([d['prediction'] for d in result['digits']],[0,1,2])
    def test_segmentation_orders_digits_and_rejects_blank_and_long_input(self):
        image = Image.new('RGB', (240, 80), 'white')
        draw = ImageDraw.Draw(image)
        for x in (20, 80, 160):
            draw.rectangle((x, 20, x+10, 60), fill='black')
        self.assertEqual([b[0] for b in split_digits(image)], [20, 80, 160])
        self.assertEqual(split_digits(ImageOps.invert(image)), split_digits(image))
        with self.assertRaises(ValueError): split_digits(Image.new('RGB', (100, 100), 'white'))
        for x in range(9): draw.rectangle((x*25, 0, x*25+5, 70), fill='black')
        with self.assertRaises(ValueError): split_digits(image)

    def test_real_sequence_preserves_leading_zero_and_one_model(self):
        import pyarrow.parquet as pq
        root = Path(__file__).resolve().parents[1]
        samples = pq.read_table(root/'data/mnist/test-00000-of-00001.parquet').to_pydict()
        image = Image.new('RGB', (280, 72), 'white')
        for i, digit in enumerate('00127'):
            index = samples['label'].index(int(digit))
            source = Image.open(io.BytesIO(samples['image'][index]['bytes'])).convert('L')
            image.paste(ImageOps.invert(source).resize((40,40)), (i*56+8,16))
        with TestClient(app) as client:
            for source in (image, ImageOps.invert(image)):
                buffer = io.BytesIO(); source.save(buffer,'PNG')
                response = client.post('/predict-sequence', files={'file': ('digits.png',buffer.getvalue(),'image/png')})
                self.assertEqual(response.status_code,200,response.text)
                result = response.json()
                self.assertEqual(result['text'],'00127')
                self.assertEqual(len(result['digits']),5)
                self.assertTrue(all(d['modelId']==result['modelId'] for d in result['digits']))
            self.assertEqual(client.post('/predict-sequence',files={'file': ('bad.png',b'bad','image/png')}).status_code,400)
